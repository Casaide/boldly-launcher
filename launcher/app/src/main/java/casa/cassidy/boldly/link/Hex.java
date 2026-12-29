package casa.cassidy.boldly.link;

import java.util.regex.Pattern;

final class Hex {
  static final Pattern HEX64 = Pattern.compile("[0-9a-f]{64}");

  private Hex() {}

  static String of(byte[] bytes) {
    StringBuilder b = new StringBuilder(bytes.length * 2);
    for (byte x : bytes) b.append(Character.forDigit((x >> 4) & 0xf, 16)).append(Character.forDigit(x & 0xf, 16));
    return b.toString();
  }

  static byte[] bytes(String hex) {
    return Nip44.hex(hex);
  }
}
