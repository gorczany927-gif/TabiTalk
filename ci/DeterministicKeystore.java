/*
 * TabiTalk (旅日通) — deterministic release keystore.
 *
 * Why: the app must always be signed with the same key so each new build installs over the
 * previous one (keeping the gigabytes of downloaded models). This fork is public, so the
 * keystore can never be printed in a CI log or published as an artifact, and the owner has no
 * computer to create one. Instead the owner saves ONE secret (KEYSTORE_PASSWORD, a long password
 * they make up) and this program derives the SAME signing key from it on every CI run:
 *
 *   private key  = scrypt(password, fixed salt) mod n      (EC P-256)
 *   certificate  = self-signed, fixed subject/serial/dates, signed with deterministic ECDSA
 *                  (RFC 6979), so the certificate bytes are identical on every run.
 *
 * The password is the only secret. It must be long (16+ characters), because anyone who
 * guesses it could sign an update. If KEYSTORE_BASE64 is set the workflow uses that instead.
 *
 * Usage: java -cp bcprov.jar:bcpkix.jar DeterministicKeystore.java <out.p12> <alias>
 *        (password is read from the TABITALK_KEYSTORE_PASSWORD environment variable)
 * Prints the SHA-256 fingerprint of the certificate (public information, safe to log).
 */
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.crypto.generators.SCrypt;
import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jce.spec.ECNamedCurveParameterSpec;
import org.bouncycastle.jce.spec.ECPrivateKeySpec;
import org.bouncycastle.jce.spec.ECPublicKeySpec;
import org.bouncycastle.math.ec.ECPoint;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.asn1.ASN1EncodableVector;
import org.bouncycastle.asn1.ASN1Integer;
import org.bouncycastle.asn1.DERSequence;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.bouncycastle.asn1.x9.X9ObjectIdentifiers;
import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.params.ECDomainParameters;
import org.bouncycastle.crypto.params.ECPrivateKeyParameters;
import org.bouncycastle.crypto.signers.ECDSASigner;
import org.bouncycastle.crypto.signers.HMacDSAKCalculator;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;

import java.io.FileOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.HexFormat;

public class DeterministicKeystore {
    private static final byte[] SALT = "TabiTalk-release-signing-key-v1".getBytes(StandardCharsets.UTF_8);

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("usage: DeterministicKeystore <out.p12> <alias>");
            System.exit(2);
        }
        String password = System.getenv("TABITALK_KEYSTORE_PASSWORD");
        if (password == null || password.length() < 12) {
            System.err.println("KEYSTORE_PASSWORD 太短或没有设置（至少 12 位，建议 16 位以上）。");
            System.exit(3);
        }
        Security.addProvider(new BouncyCastleProvider());

        ECNamedCurveParameterSpec curve = ECNamedCurveTable.getParameterSpec("secp256r1");
        BigInteger n = curve.getN();
        // scrypt N=2^17, r=8, p=1: about 128 MB and well under a second; makes guessing slow
        byte[] seed = SCrypt.generate(password.getBytes(StandardCharsets.UTF_8), SALT, 1 << 17, 8, 1, 48);
        BigInteger d = new BigInteger(1, seed).mod(n.subtract(BigInteger.ONE)).add(BigInteger.ONE);
        ECPoint q = curve.getG().multiply(d).normalize();

        KeyFactory kf = KeyFactory.getInstance("EC", "BC");
        PrivateKey priv = kf.generatePrivate(new ECPrivateKeySpec(d, curve));
        PublicKey pub = kf.generatePublic(new ECPublicKeySpec(q, curve));

        X500Name name = new X500Name("CN=TabiTalk, O=TabiTalk, C=CN");
        Date notBefore = new Date(1767225600000L);  // 2026-01-01T00:00:00Z
        Date notAfter = new Date(3345062400000L);   // 2076-01-01T00:00:00Z
        X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                name, BigInteger.ONE, notBefore, notAfter, name, pub);
        // ECDSA with deterministic k (RFC 6979): the certificate has the same bytes every run
        ContentSigner signer = new DeterministicEcdsaSigner(d, curve);
        X509Certificate cert = new JcaX509CertificateConverter().setProvider("BC").getCertificate(builder.build(signer));

        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        char[] pw = password.toCharArray();
        ks.setKeyEntry(args[1], priv, pw, new X509Certificate[]{cert});
        try (FileOutputStream out = new FileOutputStream(args[0])) {
            ks.store(out, pw);
        }
        byte[] fp = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
        System.out.println("Signing certificate SHA-256: " + HexFormat.of().formatHex(fp));
    }

    /** SHA-256 + ECDSA (RFC 6979 deterministic k), encoded as a standard ecdsa-with-SHA256 signature. */
    static final class DeterministicEcdsaSigner implements ContentSigner {
        private final ECPrivateKeyParameters key;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        DeterministicEcdsaSigner(BigInteger d, ECNamedCurveParameterSpec curve) {
            this.key = new ECPrivateKeyParameters(d,
                    new ECDomainParameters(curve.getCurve(), curve.getG(), curve.getN(), curve.getH()));
        }

        @Override public AlgorithmIdentifier getAlgorithmIdentifier() {
            return new AlgorithmIdentifier(X9ObjectIdentifiers.ecdsa_with_SHA256);
        }

        @Override public OutputStream getOutputStream() { return buffer; }

        @Override public byte[] getSignature() {
            try {
                SHA256Digest digest = new SHA256Digest();
                byte[] data = buffer.toByteArray();
                digest.update(data, 0, data.length);
                byte[] hash = new byte[32];
                digest.doFinal(hash, 0);
                ECDSASigner ecdsa = new ECDSASigner(new HMacDSAKCalculator(new SHA256Digest()));
                ecdsa.init(true, key);
                BigInteger[] rs = ecdsa.generateSignature(hash);
                ASN1EncodableVector v = new ASN1EncodableVector();
                v.add(new ASN1Integer(rs[0]));
                v.add(new ASN1Integer(rs[1]));
                return new DERSequence(v).getEncoded();
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        }
    }
}
