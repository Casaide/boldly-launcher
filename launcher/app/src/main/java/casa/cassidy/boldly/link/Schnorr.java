package casa.cassidy.boldly.link;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

// secp256k1 keys and BIP-340 Schnorr signatures, which every Nostr event
// carries: Android has neither. Plain BigInteger math, enough for a few
// signatures a minute. Checked against BIP-340's own test vectors
// (boldly/test/check.sh).
final class Schnorr {
  static final BigInteger P =
      new BigInteger("fffffffffffffffffffffffffffffffffffffffffffffffffffffffefffffc2f", 16);
  static final BigInteger N =
      new BigInteger("fffffffffffffffffffffffffffffffebaaedce6af48a03bbfd25e8cd0364141", 16);
  private static final BigInteger[] G = {
    new BigInteger("79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798", 16),
    new BigInteger("483ada7726a3c4655da4fbfc0e1108a8fd17b448a68554199c47d08ffb10d4b8", 16)
  };

  private Schnorr() {}

  // A new secret key: 32 random bytes below the curve's order.
  static byte[] secret() {
    SecureRandom random = new SecureRandom();
    byte[] out = new byte[32];
    while (true) {
      random.nextBytes(out);
      BigInteger d = new BigInteger(1, out);
      if (d.signum() > 0 && d.compareTo(N) < 0) return out;
    }
  }

  // The x-only public key (32 bytes) of a secret.
  static byte[] publicKey(byte[] secret) {
    return fixed(multiply(G, new BigInteger(1, secret))[0]);
  }

  // The 64-byte signature of a 32-byte message, with 32 bytes of aux
  // randomness (fresh when null).
  static byte[] sign(byte[] message, byte[] secret, byte[] aux) {
    BigInteger d0 = new BigInteger(1, secret);
    if (d0.signum() == 0 || d0.compareTo(N) >= 0) throw new IllegalArgumentException("secret out of range");
    if (aux == null) {
      aux = new byte[32];
      new SecureRandom().nextBytes(aux);
    }
    BigInteger[] point = multiply(G, d0);
    BigInteger d = point[1].testBit(0) ? N.subtract(d0) : d0;
    byte[] px = fixed(point[0]);
    byte[] t = xor(fixed(d), tagged("BIP0340/aux", aux));
    BigInteger k0 = new BigInteger(1, tagged("BIP0340/nonce", t, px, message)).mod(N);
    if (k0.signum() == 0) throw new IllegalStateException("nonce is zero");
    BigInteger[] r = multiply(G, k0);
    BigInteger k = r[1].testBit(0) ? N.subtract(k0) : k0;
    byte[] rx = fixed(r[0]);
    BigInteger e = new BigInteger(1, tagged("BIP0340/challenge", rx, px, message)).mod(N);
    byte[] out = new byte[64];
    System.arraycopy(rx, 0, out, 0, 32);
    System.arraycopy(fixed(k.add(e.multiply(d)).mod(N)), 0, out, 32, 32);
    return out;
  }

  static boolean verify(byte[] message, byte[] publicKey, byte[] signature) {
    if (publicKey.length != 32 || signature.length != 64) return false;
    BigInteger[] p = lift(new BigInteger(1, publicKey));
    if (p == null) return false;
    BigInteger r = new BigInteger(1, java.util.Arrays.copyOfRange(signature, 0, 32));
    BigInteger s = new BigInteger(1, java.util.Arrays.copyOfRange(signature, 32, 64));
    if (r.compareTo(P) >= 0 || s.compareTo(N) >= 0) return false;
    BigInteger e = new BigInteger(1, tagged("BIP0340/challenge", java.util.Arrays.copyOfRange(signature, 0, 32), publicKey, message)).mod(N);
    BigInteger[] sg = multiplyJ(G, s);
    BigInteger[] ep = multiplyJ(p, N.subtract(e));
    BigInteger[] sum = affine(add(sg, ep));
    return sum != null && !sum[1].testBit(0) && sum[0].equals(r);
  }

  static byte[] tagged(String tag, byte[]... parts) {
    try {
      MessageDigest sha = MessageDigest.getInstance("SHA-256");
      byte[] t = sha.digest(tag.getBytes(StandardCharsets.UTF_8));
      sha.update(t);
      sha.update(t);
      for (byte[] part : parts) sha.update(part);
      return sha.digest();
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  // The point with this x and an even y, or null if there's none.
  static BigInteger[] lift(BigInteger x) {
    if (x.compareTo(P) >= 0) return null;
    BigInteger c = x.modPow(BigInteger.valueOf(3), P).add(BigInteger.valueOf(7)).mod(P);
    BigInteger y = c.modPow(P.add(BigInteger.ONE).shiftRight(2), P);
    if (!y.multiply(y).mod(P).equals(c)) return null;
    if (y.testBit(0)) y = P.subtract(y);
    return new BigInteger[] {x, y};
  }

  // d·point in affine coordinates (never at infinity for 0 < d < N).
  private static BigInteger[] multiply(BigInteger[] point, BigInteger d) {
    return affine(multiplyJ(point, d));
  }

  // By a Montgomery ladder in Jacobian coordinates: the same steps for
  // every bit of the secret.
  private static BigInteger[] multiplyJ(BigInteger[] point, BigInteger d) {
    BigInteger[] r0 = {BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO};
    BigInteger[] r1 = {point[0], point[1], BigInteger.ONE};
    for (int i = 255; i >= 0; i--) {
      if (d.testBit(i)) {
        r0 = add(r0, r1);
        r1 = twice(r1);
      } else {
        r1 = add(r0, r1);
        r0 = twice(r0);
      }
    }
    return r0;
  }

  private static BigInteger[] affine(BigInteger[] j) {
    if (j[2].signum() == 0) return null;
    BigInteger z = j[2].modInverse(P);
    BigInteger z2 = z.multiply(z).mod(P);
    return new BigInteger[] {j[0].multiply(z2).mod(P), j[1].multiply(z2).multiply(z).mod(P)};
  }

  private static BigInteger[] twice(BigInteger[] a) {
    if (a[2].signum() == 0 || a[1].signum() == 0) return new BigInteger[] {BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO};
    BigInteger ysq = a[1].multiply(a[1]).mod(P);
    BigInteger s = a[0].multiply(ysq).shiftLeft(2).mod(P);
    BigInteger m = a[0].multiply(a[0]).multiply(BigInteger.valueOf(3)).mod(P);
    BigInteger x = m.multiply(m).subtract(s.shiftLeft(1)).mod(P);
    BigInteger y = m.multiply(s.subtract(x)).subtract(ysq.multiply(ysq).shiftLeft(3)).mod(P);
    BigInteger z = a[1].multiply(a[2]).shiftLeft(1).mod(P);
    return new BigInteger[] {x, y, z};
  }

  private static BigInteger[] add(BigInteger[] a, BigInteger[] b) {
    if (a[2].signum() == 0) return b;
    if (b[2].signum() == 0) return a;
    BigInteger z1 = a[2].multiply(a[2]).mod(P);
    BigInteger z2 = b[2].multiply(b[2]).mod(P);
    BigInteger u1 = a[0].multiply(z2).mod(P);
    BigInteger u2 = b[0].multiply(z1).mod(P);
    BigInteger s1 = a[1].multiply(z2).multiply(b[2]).mod(P);
    BigInteger s2 = b[1].multiply(z1).multiply(a[2]).mod(P);
    if (u1.equals(u2)) {
      if (s1.equals(s2)) return twice(a);
      return new BigInteger[] {BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO};
    }
    BigInteger h = u2.subtract(u1).mod(P);
    BigInteger r = s2.subtract(s1).mod(P);
    BigInteger h2 = h.multiply(h).mod(P);
    BigInteger h3 = h2.multiply(h).mod(P);
    BigInteger u1h2 = u1.multiply(h2).mod(P);
    BigInteger x = r.multiply(r).subtract(h3).subtract(u1h2.shiftLeft(1)).mod(P);
    BigInteger y = r.multiply(u1h2.subtract(x)).subtract(s1.multiply(h3)).mod(P);
    BigInteger z = h.multiply(a[2]).multiply(b[2]).mod(P);
    return new BigInteger[] {x, y, z};
  }

  private static byte[] xor(byte[] a, byte[] b) {
    byte[] out = new byte[a.length];
    for (int i = 0; i < a.length; i++) out[i] = (byte) (a[i] ^ b[i]);
    return out;
  }

  static byte[] fixed(BigInteger x) {
    byte[] raw = x.toByteArray();
    byte[] out = new byte[32];
    int from = Math.max(0, raw.length - 32);
    System.arraycopy(raw, from, out, 32 - (raw.length - from), raw.length - from);
    return out;
  }
}
