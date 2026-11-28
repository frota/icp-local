package io.github.frota.pkilocal.feature.website;

import io.github.frota.pkilocal.feature.rootca.RootRepository;
import io.github.frota.pkilocal.feature.intermediateca.IntermediateRepository;
import io.github.frota.pkilocal.feature.intermediateca.IntermediateCertificateService;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import static io.github.frota.pkilocal.ui.Messages.text;

/** Bridges the two existing collections without changing their persisted formats. */
public final class WebsiteIssuerService {

    public enum Type {
        ROOT, INTERMEDIATE
    }
    public record Reference(Type type, UUID id) {
    }
    public record Choice(Reference reference, String name, List<X509Certificate> chain) {
        public Choice {
            chain = List.copyOf(chain);
        }

        public X509Certificate certificate() {
            return chain.get(0);
        }

        @Override
        public String toString() {
            return name + " (" + text("website.issuer." + reference.type()) + ")";
        }
    }

    public record Material(PrivateKey privateKey, List<X509Certificate> chain) {
        public Material {
            chain = List.copyOf(chain);
        }

        public X509Certificate certificate() {
            return chain.get(0);
        }
    }

    private final RootRepository roots;
    private final IntermediateRepository intermediates;

    public WebsiteIssuerService(RootRepository roots, IntermediateRepository intermediates) {
        this.roots = roots; this.intermediates = intermediates;
    }

    public List<Choice> list() throws Exception {
        List<Choice> result = new ArrayList<>();
        for (var entry : roots.list()) {
            if (entry.damaged())
                continue;

            try {
                List<X509Certificate> chain = List.of(entry.certificate()); validateChain(chain, true);
                result.add(new Choice(new Reference(Type.ROOT, entry.id()), entry.name(), chain));
            } catch (GeneralSecurityException | IllegalArgumentException ignored) {
            }
        }

        for (var entry : intermediates.list()) {
            if (entry.damaged())
                continue;

            try {
                var chain = intermediates.issuerChain(entry.id()); validateChain(chain, true);
                result.add(new Choice(new Reference(Type.INTERMEDIATE, entry.id()), entry.name(), chain));
            } catch (Exception ignored) {
                /* A damaged identity must not hide other available issuers */
            }
        }
        result.sort(Comparator.comparing(Choice::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(result);
    }
    public Material unlock(Reference reference, char[] password) throws Exception {
        Material material;
        if (reference.type() == Type.ROOT) {
            var root = roots.unlock(reference.id(), password);
            material = new Material(root.privateKey(), List.of(root.certificate()));
        } else {
            var intermediate = intermediates.unlock(reference.id(), password);
            material = new Material(intermediate.privateKey(), intermediate.chain());
        }
        validateChain(material.chain(), true);
        verifyKey(material.privateKey(), material.certificate());
        return material;
    }

    public static void verifyKey(PrivateKey key, X509Certificate certificate) throws GeneralSecurityException {
        Signature signature = Signature.getInstance(WebsiteCertificateService.signature(certificate), IntermediateCertificateService.PROVIDER);
        byte[] challenge = new byte[32];
        new SecureRandom().nextBytes(challenge);
        signature.initSign(key);
        signature.update(challenge);
        byte[] signed = signature.sign();
        signature.initVerify(certificate.getPublicKey());
        signature.update(challenge);
        if (!signature.verify(signed))
            throw new InvalidKeyException("Key does not match certificate");
    }

    public static void validateChain(List<X509Certificate> chain, boolean current) throws GeneralSecurityException {
        if (chain.isEmpty())
            throw WebsiteRequest.invalid("issuer");

        for (int i = 0; i < chain.size(); i++) {
            var certificate = chain.get(i);
            if (current)
                certificate.checkValidity();
            boolean[] usage = certificate.getKeyUsage();
            if (certificate.getBasicConstraints() < i || usage == null || usage.length <= 5 || !usage[5])
                throw WebsiteRequest.invalid("issuer");
            WebsiteCertificateService.signature(certificate);
            var parent = chain.get(Math.min(i + 1, chain.size() - 1));
            if (!certificate.getIssuerX500Principal().equals(parent.getSubjectX500Principal()))
                throw WebsiteRequest.invalid("issuer");
            certificate.verify(parent.getPublicKey(), IntermediateCertificateService.PROVIDER);
        }
    }

}
