package casa.cassidy.boldly.link;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

// One Nostr event (NIP-01). Its id is the SHA-256 of a serialisation the NIP
// pins down to the byte, so this writes JSON itself: org.json escapes "/"
// and would give another id than every other Nostr client.
final class Event {
  final String pubkey;
  final long createdAt;
  final int kind;
  final List<List<String>> tags;
  final String content;
  String id;
  String sig;

  Event(String pubkey, long createdAt, int kind, List<List<String>> tags, String content) {
    this.pubkey = pubkey;
    this.createdAt = createdAt;
    this.kind = kind;
    this.tags = tags;
    this.content = content;
    this.id = Hex.of(sha256(serial().getBytes(StandardCharsets.UTF_8)));
  }

  // Signed with this secret, whose public key must be `pubkey`.
  Event sign(byte[] secret) {
    sig = Hex.of(Schnorr.sign(Hex.bytes(id), secret, null));
    return this;
  }

  // Its id is what it says, and its signature is its author's.
  boolean valid() {
    return sig != null && Hex.HEX64.matcher(pubkey).matches() && sig.matches("[0-9a-f]{128}")
        && id.equals(Hex.of(sha256(serial().getBytes(StandardCharsets.UTF_8))))
        && Schnorr.verify(Hex.bytes(id), Hex.bytes(pubkey), Hex.bytes(sig));
  }

  // [0, pubkey, created_at, kind, tags, content]
  String serial() {
    StringBuilder b = new StringBuilder("[0,");
    string(b, pubkey).append(',').append(createdAt).append(',').append(kind).append(',');
    tagsTo(b);
    b.append(',');
    return string(b, content).append(']').toString();
  }

  String json() {
    StringBuilder b = new StringBuilder("{\"id\":");
    string(b, id).append(",\"pubkey\":");
    string(b, pubkey).append(",\"created_at\":").append(createdAt).append(",\"kind\":").append(kind).append(",\"tags\":");
    tagsTo(b);
    b.append(",\"content\":");
    string(b, content);
    if (sig != null) string(b.append(",\"sig\":"), sig);
    return b.append('}').toString();
  }

  // Read from JSON; null if it isn't an event. The id is worked out, and
  // must match the one it carries if it carries one.
  static Event parse(JSONObject o) {
    try {
      JSONArray t = o.getJSONArray("tags");
      List<List<String>> tags = new ArrayList<>();
      for (int i = 0; i < t.length(); i++) {
        JSONArray tag = t.getJSONArray(i);
        List<String> one = new ArrayList<>();
        for (int j = 0; j < tag.length(); j++) one.add(tag.getString(j));
        tags.add(one);
      }
      Event e = new Event(o.getString("pubkey"), o.getLong("created_at"), o.getInt("kind"), tags, o.getString("content"));
      if (o.has("id") && !o.getString("id").equals(e.id)) return null;
      e.sig = o.optString("sig", null);
      return e;
    } catch (JSONException e) {
      return null;
    }
  }

  // The first value of the first tag with this name, or null.
  String tag(String name) {
    for (List<String> t : tags) if (t.size() > 1 && t.get(0).equals(name)) return t.get(1);
    return null;
  }

  private void tagsTo(StringBuilder b) {
    b.append('[');
    for (int i = 0; i < tags.size(); i++) {
      if (i > 0) b.append(',');
      b.append('[');
      List<String> tag = tags.get(i);
      for (int j = 0; j < tag.size(); j++) {
        if (j > 0) b.append(',');
        string(b, tag.get(j));
      }
      b.append(']');
    }
    b.append(']');
  }

  // As JSON.stringify writes a string, which NIP-01 follows.
  static StringBuilder string(StringBuilder b, String s) {
    b.append('"');
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      switch (c) {
        case '"': b.append("\\\""); break;
        case '\\': b.append("\\\\"); break;
        case '\n': b.append("\\n"); break;
        case '\r': b.append("\\r"); break;
        case '\t': b.append("\\t"); break;
        case '\b': b.append("\\b"); break;
        case '\f': b.append("\\f"); break;
        default:
          if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
          else b.append(c);
      }
    }
    return b.append('"');
  }

  static byte[] sha256(byte[] data) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(data);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
