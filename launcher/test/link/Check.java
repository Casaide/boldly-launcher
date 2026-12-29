package casa.cassidy.boldly.link;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

// Boldly's Nostr code on a desktop JVM: NIP-44 and BIP-340 against their own
// test vectors, and gift wraps both ways with nostr-tools (wraps.cjs).
//   sh boldly/test/link/check.sh
public class Check {
  static int failed = 0;
  static int passed = 0;

  public static void main(String[] args) throws Exception {
    JSONObject v2 = new JSONObject(read(args[0])).getJSONObject("v2");
    JSONObject valid = v2.getJSONObject("valid");
    JSONArray messages = valid.getJSONArray("encrypt_decrypt");
    for (int i = 0; i < messages.length(); i++) {
      JSONObject c = messages.getJSONObject(i);
      byte[] key = Hex.bytes(c.getString("conversation_key"));
      String made = Nip44.encrypt(c.getString("plaintext"), key, Hex.bytes(c.getString("nonce")));
      expect("encrypt " + i, made.equals(c.getString("payload")));
      expect("decrypt " + i, c.getString("plaintext").equals(Nip44.decrypt(made, key)));
    }
    JSONArray pubs = valid.getJSONArray("get_conversation_key");
    for (int i = 0; i < pubs.length(); i++) {
      JSONObject c = pubs.getJSONObject(i);
      byte[] got = Nip44.conversationKey(Hex.bytes(c.getString("sec1")), Hex.bytes(c.getString("pub2")));
      expect("conversation key " + i, got != null && Hex.of(got).equals(c.getString("conversation_key")));
    }

    List<String> rows = Files.readAllLines(Path.of(args[1]));
    for (String row : rows.subList(1, rows.size())) {
      String[] f = row.split(",", -1);
      byte[] pub = Hex.bytes(f[2].toLowerCase());
      byte[] msg = Hex.bytes(f[4].toLowerCase());
      byte[] sig = Hex.bytes(f[5].toLowerCase());
      boolean ok = f[6].equals("TRUE");
      if (!f[1].isEmpty()) {
        byte[] secret = Hex.bytes(f[1].toLowerCase());
        expect("BIP-340 " + f[0] + " public key", Hex.of(Schnorr.publicKey(secret)).equals(f[2].toLowerCase()));
        expect("BIP-340 " + f[0] + " signs", Hex.of(Schnorr.sign(msg, secret, Hex.bytes(f[3].toLowerCase()))).equals(f[5].toLowerCase()));
      }
      boolean got;
      try {
        got = Schnorr.verify(msg, pub, sig);
      } catch (RuntimeException e) {
        got = false;
      }
      expect("BIP-340 " + f[0] + " verifies " + ok + " " + f[7], got == ok);
    }

    JSONObject theirs = new JSONObject(read(args[2]));
    byte[] me = Hex.bytes(theirs.getString("secret"));
    JSONArray cases = theirs.getJSONArray("cases");
    for (int i = 0; i < cases.length(); i++) {
      JSONObject c = cases.getJSONObject(i);
      Gift.Note n = Gift.open(me, c.getJSONObject("wrap"));
      if (c.isNull("want")) {
        expect("refused: " + c.getString("name"), n == null);
        continue;
      }
      JSONObject w = c.getJSONObject("want");
      expect("opened: " + c.getString("name"), n != null && n.from.equals(w.getString("from")) && n.kind == w.getInt("kind") && n.content.equals(w.getString("content")));
    }

    // Ours, for wraps.cjs to open: written to args[3].
    byte[] secret = Schnorr.secret();
    String friend = Hex.of(Schnorr.publicKey(Hex.bytes(theirs.getString("friend"))));
    long now = System.currentTimeMillis() / 1000;
    JSONArray ours = new JSONArray();
    ours.put(new JSONObject(Gift.chat(secret, friend, "status.json: home.json used 👍 \"ok\"\n/done", now).json()));
    ours.put(new JSONObject(Gift.data(secret, friend, "boldly/status", "{\"files\":{}}", now).json()));
    Files.writeString(Path.of(args[3]), new JSONObject().put("secret", theirs.getString("friend")).put("from", Hex.of(Schnorr.publicKey(secret))).put("wraps", ours).toString());

    // And one of ours opened by ourselves, the other way round.
    byte[] reader = Schnorr.secret();
    Event wrap = Gift.chat(secret, Hex.of(Schnorr.publicKey(reader)), "round trip", now);
    Gift.Note back = Gift.open(reader, new JSONObject(wrap.json()));
    expect("our own wrap opens", back != null && back.content.equals("round trip") && back.from.equals(Hex.of(Schnorr.publicKey(secret))));
    expect("not by anyone else", Gift.open(Schnorr.secret(), new JSONObject(wrap.json())) == null);

    System.out.println(passed + " passed, " + failed + " failed");
    if (failed > 0) System.exit(1);
  }

  static void expect(String what, boolean ok) {
    if (ok) passed++;
    else {
      failed++;
      System.out.println("FAILED " + what);
    }
  }

  static String read(String file) throws Exception {
    return new String(Files.readAllBytes(Path.of(file)), StandardCharsets.UTF_8);
  }
}
