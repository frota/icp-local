package io.github.frota.pkilocal.feature.pdfsign;

import org.bouncycastle.operator.ContentSigner;

import java.security.cert.X509Certificate;
import java.util.List;

/** A signing operation, rather than an exportable key: future token sources can implement this contract. */
public interface SigningIdentity extends AutoCloseable {

    String alias();

    List<X509Certificate> chain();

    ContentSigner newSigner() throws Exception;

    default X509Certificate certificate() {
        return chain().get(0);
    }

    @Override
    void close();

}
