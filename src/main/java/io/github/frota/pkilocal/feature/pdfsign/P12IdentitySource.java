package io.github.frota.pkilocal.feature.pdfsign;

import io.github.frota.pkilocal.feature.rootca.RootCertificateService;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

public final class P12IdentitySource {

    /** Does not retain or change the caller's password. The caller must clear its buffer. */
    public List<SigningIdentity> load(Path path, char[] password, BooleanSupplier cancelled) throws Exception {
        var result = new ArrayList<SigningIdentity>();
        try {
            PdfSigningService.checkCancelled(cancelled);
            KeyStore store = KeyStore.getInstance("PKCS12", RootCertificateService.PROVIDER);
            try (var input = Files.newInputStream(path)) {
                store.load(input, password);
            } catch (java.io.IOException ex) {
                throw new java.io.IOException("pdf.error.p12", ex);
            }
            var aliases = store.aliases();
            while (aliases.hasMoreElements()) {
                PdfSigningService.checkCancelled(cancelled);
                String alias = aliases.nextElement();
                if (!store.isKeyEntry(alias))
                    continue;
                if (!(store.getKey(alias, password) instanceof PrivateKey key))
                    continue;
                var certificates = store.getCertificateChain(alias);
                if (certificates == null || certificates.length == 0)
                    continue;
                List<X509Certificate> chain = Arrays.stream(certificates).map(X509Certificate.class::cast).toList();
                result.add(new Identity(alias, chain, key));
            }
            if (result.isEmpty())
                throw new IllegalArgumentException("pdf.error.noKeys");
            PdfSigningService.checkCancelled(cancelled);
            return List.copyOf(result);
        } catch (Exception ex) {
            result.forEach(SigningIdentity::close);
            throw ex;
        }
    }

    private static final class Identity implements SigningIdentity {

        private final String alias;
        private final List<X509Certificate> chain;
        private PrivateKey key;

        private Identity(String alias, List<X509Certificate> chain, PrivateKey key) {
            this.alias = alias;
            this.chain = List.copyOf(chain);
            this.key = key;
        }

        @Override
        public String alias() {
            return alias;
        }

        @Override
        public List<X509Certificate> chain() {
            return chain;
        }

        @Override
        public ContentSigner newSigner() throws Exception {
            if (key == null)
                throw new IllegalStateException("pdf.error.noKeys");
            String algorithm = switch (key.getAlgorithm()) {
                case "RSA" -> "SHA256withRSA";
                case "EC", "ECDSA" -> "SHA256withECDSA";
                default -> throw new IllegalArgumentException("pdf.error.algorithm");
            };
            return new JcaContentSignerBuilder(algorithm).setProvider(RootCertificateService.PROVIDER).build(key);
        }

        @Override
        public void close() {
            // Dropping the last application reference releases the key for GC; Java cannot guarantee zeroization of provider keys.
            key = null;
        }

    }

}
