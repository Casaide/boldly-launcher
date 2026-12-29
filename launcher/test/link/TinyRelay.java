package casa.cassidy.boldly.link;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

// A Nostr relay small enough for tests, on ws://127.0.0.1: stores events,
// answers OK, serves REQ filters on kinds, #p and since, then EOSE, and
// passes new events to open subscriptions. Never for real use.
public class TinyRelay {
  final ServerSocket server;
  final List<JSONObject> events = new CopyOnWriteArrayList<>();
  final List<Client> clients = new CopyOnWriteArrayList<>();

  TinyRelay() throws IOException {
    server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
    Thread t = new Thread(this::accept);
    t.setDaemon(true);
    t.start();
  }

  String url() { return "ws://127.0.0.1:" + server.getLocalPort(); }

  void accept() {
    while (true) {
      try {
        Socket s = server.accept();
        Client c = new Client(s);
        clients.add(c);
        Thread t = new Thread(c);
        t.setDaemon(true);
        t.start();
      } catch (IOException e) { return; }
    }
  }

  class Client implements Runnable {
    final Socket socket;
    final InputStream in;
    final OutputStream out;
    final Map<String, JSONObject> subs = new ConcurrentHashMap<>();

    Client(Socket s) throws IOException { socket = s; in = new BufferedInputStream(s.getInputStream()); out = s.getOutputStream(); }

    public void run() {
      try {
        handshake();
        while (true) {
          String text = frame();
          if (text == null) break;
          handle(new JSONArray(text));
        }
      } catch (Exception e) {
      } finally {
        clients.remove(this);
        try { socket.close(); } catch (IOException e) {}
      }
    }

    void handshake() throws Exception {
      String key = null;
      StringBuilder line = new StringBuilder();
      while (true) {
        int b = in.read();
        if (b == -1) throw new EOFException();
        if (b == '\n') {
          String l = line.toString().trim();
          if (l.isEmpty()) break;
          if (l.toLowerCase().startsWith("sec-websocket-key:")) key = l.substring(18).trim();
          line.setLength(0);
        } else line.append((char) b);
      }
      byte[] h = MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII));
      String accept = Base64.getEncoder().encodeToString(h);
      out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
      out.flush();
    }

    String frame() throws IOException {
      ByteArrayOutputStream msg = new ByteArrayOutputStream();
      while (true) {
        int b0 = in.read();
        if (b0 == -1) return null;
        int b1 = in.read();
        long len = b1 & 0x7f;
        if (len == 126) len = (in.read() << 8) | in.read();
        else if (len == 127) { len = 0; for (int i = 0; i < 8; i++) len = (len << 8) | in.read(); }
        byte[] mask = new byte[4];
        if ((b1 & 0x80) != 0) new DataInputStream(in).readFully(mask);
        byte[] data = new byte[(int) len];
        new DataInputStream(in).readFully(data);
        for (int i = 0; i < data.length; i++) data[i] ^= mask[i % 4];
        int op = b0 & 0x0f;
        if (op == 8) return null;
        if (op == 9) { send(10, data); continue; }
        if (op == 10) continue;
        msg.write(data);
        if ((b0 & 0x80) != 0) return msg.toString(StandardCharsets.UTF_8);
      }
    }

    synchronized void send(int op, byte[] data) throws IOException {
      out.write(0x80 | op);
      if (data.length < 126) out.write(data.length);
      else if (data.length < 65536) { out.write(126); out.write(data.length >> 8); out.write(data.length); }
      else { out.write(127); for (int i = 7; i >= 0; i--) out.write((int) ((long) data.length >> (8 * i))); }
      out.write(data);
      out.flush();
    }

    void send(JSONArray m) { try { send(1, m.toString().getBytes(StandardCharsets.UTF_8)); } catch (IOException e) {} }

    void handle(JSONArray m) {
      String type = m.getString(0);
      if (type.equals("EVENT")) {
        JSONObject e = m.getJSONObject(1);
        events.add(e);
        send(new JSONArray().put("OK").put(e.getString("id")).put(true).put(""));
        for (Client c : clients) for (Map.Entry<String, JSONObject> s : c.subs.entrySet()) if (matches(s.getValue(), e)) c.send(new JSONArray().put("EVENT").put(s.getKey()).put(e));
      } else if (type.equals("REQ")) {
        String id = m.getString(1);
        JSONObject f = m.getJSONObject(2);
        subs.put(id, f);
        for (JSONObject e : events) if (matches(f, e)) send(new JSONArray().put("EVENT").put(id).put(e));
        send(new JSONArray().put("EOSE").put(id));
      } else if (type.equals("CLOSE")) subs.remove(m.getString(1));
    }
  }

  static boolean matches(JSONObject f, JSONObject e) {
    if (f.has("kinds")) {
      boolean ok = false;
      JSONArray k = f.getJSONArray("kinds");
      for (int i = 0; i < k.length(); i++) if (k.getInt(i) == e.getInt("kind")) ok = true;
      if (!ok) return false;
    }
    if (f.has("since") && e.getLong("created_at") < f.getLong("since")) return false;
    if (f.has("#p")) {
      String p = f.getJSONArray("#p").getString(0);
      boolean ok = false;
      JSONArray tags = e.getJSONArray("tags");
      for (int i = 0; i < tags.length(); i++) if (tags.getJSONArray(i).optString(0).equals("p") && tags.getJSONArray(i).optString(1).equals(p)) ok = true;
      if (!ok) return false;
    }
    return true;
  }

  // Run on its own for machine.cjs: prints its URL, serves until killed.
  public static void main(String[] args) throws Exception {
    TinyRelay r = new TinyRelay();
    System.out.println(r.url());
    Thread.sleep(Long.MAX_VALUE);
  }
}
