package casa.cassidy.boldly.link;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

// Private messages as NIP-17 sends them, the way anypath (and so ekho and the
// `anypath` command) does: the message (a rumor, never signed), sealed to the
// reader and signed by its writer (kind 13), inside a gift wrap from a key
// used once (kind 1059) that names only the reader. Wraps and seals are
// backdated up to two days, as NIP-59 says, so a relay can't time them.
final class Gift {
  static final int CHAT = 14;
  static final int DATA = 30078;
  static final int SEAL = 13;
  static final int WRAP = 1059;
  private static final long TWO_DAYS = 2 * 86_400;
  private static final SecureRandom RANDOM = new SecureRandom();

  // What was opened: its id (worked out, never taken), who wrote it, when
  // they say (seconds), its kind, words and tags.
  static final class Note {
    final String id;
    final String from;
    final long at;
    final int kind;
    final String content;
    final Event rumor;

    Note(Event rumor) {
      this.id = rumor.id;
      this.from = rumor.pubkey;
      this.at = rumor.createdAt;
      this.kind = rumor.kind;
      this.content = rumor.content;
      this.rumor = rumor;
    }
  }

  private Gift() {}

  // A chat message (kind 14) for `to`, as a wrap ready to publish.
  static Event chat(byte[] secret, String to, String text, long now) throws GeneralSecurityException {
    List<List<String>> tags = new ArrayList<>();
    tags.add(java.util.Arrays.asList("p", to));
    return wrap(seal(rumor(secret, CHAT, tags, text, now), secret, to, now), to, now);
  }

  // App data (NIP-78) for `to`: anypath's Data, typed by its `d` tag.
  static Event data(byte[] secret, String to, String type, String body, long now) throws GeneralSecurityException {
    List<List<String>> tags = new ArrayList<>();
    tags.add(java.util.Arrays.asList("d", type));
    return wrap(seal(rumor(secret, DATA, tags, body, now), secret, to, now), to, now);
  }

  static Event rumor(byte[] secret, int kind, List<List<String>> tags, String content, long now) {
    return new Event(Hex.of(Schnorr.publicKey(secret)), now, kind, tags, content);
  }

  static Event seal(Event rumor, byte[] secret, String to, long now) throws GeneralSecurityException {
    String content = Nip44.encrypt(rumor.json(), Nip44.conversationKey(secret, Hex.bytes(to)), null);
    return new Event(Hex.of(Schnorr.publicKey(secret)), back(now), SEAL, Collections.emptyList(), content).sign(secret);
  }

  static Event wrap(Event seal, String to, long now) throws GeneralSecurityException {
    byte[] once = Schnorr.secret();
    String content = Nip44.encrypt(seal.json(), Nip44.conversationKey(once, Hex.bytes(to)), null);
    List<List<String>> tags = new ArrayList<>();
    tags.add(java.util.Arrays.asList("p", to));
    return new Event(Hex.of(Schnorr.publicKey(once)), back(now), WRAP, tags, content).sign(once);
  }

  // A wrap's message, or null unless it's for this secret, both signatures
  // hold, and the seal's writer wrote the message inside.
  static Note open(byte[] secret, JSONObject wrapJson) {
    try {
      Event wrap = Event.parse(wrapJson);
      if (wrap == null || wrap.kind != WRAP || !wrap.valid()) return null;
      Event seal = inside(secret, wrap);
      if (seal == null || seal.kind != SEAL || !seal.valid()) return null;
      Event rumor = inside(secret, seal);
      if (rumor == null || !rumor.pubkey.equals(seal.pubkey)) return null;
      return new Note(rumor);
    } catch (GeneralSecurityException | RuntimeException e) {
      return null;
    }
  }

  private static Event inside(byte[] secret, Event outer) throws GeneralSecurityException {
    byte[] key = Nip44.conversationKey(secret, Hex.bytes(outer.pubkey));
    if (key == null) return null;
    String plain = Nip44.decrypt(outer.content, key);
    if (plain == null) return null;
    try {
      JSONObject o = new JSONObject(plain);
      o.remove("id");
      return Event.parse(o);
    } catch (JSONException e) {
      return null;
    }
  }

  private static long back(long now) {
    return now - (long) (RANDOM.nextDouble() * TWO_DAYS);
  }
}
