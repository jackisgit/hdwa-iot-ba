package com.wanda.epc.device;

import org.eclipse.milo.opcua.stack.core.util.SelfSignedCertificateBuilder;
import org.eclipse.milo.opcua.stack.core.util.SelfSignedCertificateGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.KeyPair;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;

public class KeyStoreLoader {

    private static final Logger log = LoggerFactory.getLogger(KeyStoreLoader.class);

    private static final String PASSWORD = "password";
    private static final String CLIENT_ALIAS = "client-ai";
    private static final String KEYSTORE_PATH = "security/client.pfx";

    private X509Certificate certificate;
    private KeyPair keyPair;

    public KeyStoreLoader load() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        File keyStoreFile = new File(KEYSTORE_PATH);

        if (!keyStoreFile.exists()) {
            log.info("证书文件不存在，正在生成自签名证书...");
            keyStore.load(null, PASSWORD.toCharArray());

            KeyPair keyPair = SelfSignedCertificateGenerator.generateRsaKeyPair(2048);
            SelfSignedCertificateBuilder builder = new SelfSignedCertificateBuilder(keyPair)
                    .setCommonName("GeCssOpcUaServer@EWS3_SVR")
                    .setOrganization("hdwa-iot")
                    .setOrganizationalUnit("dev")
                    .setLocalityName("Shanghai")
                    .setStateName("Shanghai")
                    .setCountryCode("CN")
                    .setApplicationUri("urn:ews3_svr:GEIP:GeCssOpcUaServer")
                    .addDnsName("localhost")
                    .addIpAddress("127.0.0.1");

            X509Certificate certificate = builder.build();

            keyStore.setKeyEntry(
                    CLIENT_ALIAS,
                    keyPair.getPrivate(),
                    PASSWORD.toCharArray(),
                    new X509Certificate[]{certificate}
            );

            keyStoreFile.getParentFile().mkdirs();
            try (FileOutputStream out = new FileOutputStream(keyStoreFile)) {
                keyStore.store(out, PASSWORD.toCharArray());
            }

            this.certificate = certificate;
            this.keyPair = keyPair;
            log.info("自签名证书已生成: {}", keyStoreFile.getAbsolutePath());
        } else {
            log.info("加载已有证书: {}", keyStoreFile.getAbsolutePath());
            try (FileInputStream in = new FileInputStream(keyStoreFile)) {
                keyStore.load(in, PASSWORD.toCharArray());
            }

            PrivateKey privateKey = (PrivateKey) keyStore.getKey(CLIENT_ALIAS, PASSWORD.toCharArray());
            certificate = (X509Certificate) keyStore.getCertificate(CLIENT_ALIAS);
            keyPair = new KeyPair(certificate.getPublicKey(), privateKey);
        }

        return this;
    }

    public X509Certificate getCertificate() {
        return certificate;
    }

    public KeyPair getKeyPair() {
        return keyPair;
    }
}
