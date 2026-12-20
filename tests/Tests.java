package app.couchrelay.tv;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;

class Tests {
  static final int total = 15 * 1024 * 1024 + 190;
  static final int chunk = 512 * 1024;
  static final Transfer t = new Transfer(chunk, true);
  static final AtomicInteger live = new AtomicInteger(), most = new AtomicInteger();
  static final AtomicBoolean cut = new AtomicBoolean();
  static String addr;

  static void ok(boolean b) {
    if (!b) throw new AssertionError();
  }

  static void respond(HttpExchange ex) throws IOException {
    int n = live.incrementAndGet();
    most.accumulateAndGet(n, Math::max);
    try {
      String[] p = ex.getRequestHeaders().getFirst("Range").substring(6).split("-");
      int a = Integer.parseInt(p[0]),
          b = Math.min(total - 1, Integer.parseInt(p[1])),
          len = b - a + 1;
      String mode = ex.getRequestURI().getPath();
      if (len > 10)
        try {
          Thread.sleep(a == 0 ? 60 : 10);
        } catch (Exception ignored) {
        }
      ex.getResponseHeaders()
          .add(
              "Content-Range",
              "bytes " + (a + (mode.equals("/bad") ? 1 : 0)) + "-" + b + "/" + total);
      ex.sendResponseHeaders(mode.equals("/ignore") ? 200 : 206, len);
      byte[] bytes = new byte[len];
      for (int i = 0; i < len; i++) bytes[i] = (byte) ((i + a) * 11 + 7);
      boolean truncate = mode.equals("/cut") && len > 200000 && cut.compareAndSet(false, true);
      ex.getResponseBody().write(bytes, 0, truncate ? 150000 : len);
    } finally {
      live.decrementAndGet();
      ex.close();
    }
  }

  static void run(String mode, String range, boolean head, int code, int start, int len)
      throws Exception {
    ByteArrayOutputStream b = new ByteArrayOutputStream();
    Transfer.Session s = t.new Session();
    try {
      s.stream(new URL(addr + mode), "", range, head, b);
    } finally {
      s.cancel();
    }
    byte[] all = b.toByteArray();
    String h = new String(all, 0, Math.min(512, all.length), "ISO-8859-1");
    int offset = h.indexOf("\r\n\r\n") + 4;
    ok(
        h.startsWith("HTTP/1.1 " + code + " ")
            && offset > 3
            && h.contains("Content-Length: " + len + "\r\n"));
    if (code == 206)
      ok(h.contains("Content-Range: bytes " + start + "-" + (start + len - 1) + "/" + total));
    ok(all.length == offset + (head ? 0 : len));
    for (int i = offset; i < all.length; i++) ok(all[i] == (byte) ((i - offset + start) * 11 + 7));
  }

  static String request(Server server, String path, String extra) throws Exception {
    try (Socket c = new Socket("127.0.0.1", server.socket.getLocalPort())) {
      c.setSoTimeout(2000);
      c.getOutputStream()
          .write(
              ("GET " + path + " HTTP/1.1\r\nHost: " + Server.HOST + "\r\n" + extra + "\r\n")
                  .getBytes("US-ASCII"));
      return Server.read(c.getInputStream(), 8192);
    }
  }

  public static void main(String[] args) throws Exception {
    ExecutorService exec = Executors.newCachedThreadPool();
    HttpServer host = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 12);
    host.setExecutor(exec);
    host.createContext("/", Tests::respond);
    host.start();
    addr = "http://127.0.0.1:" + host.getAddress().getPort();
    try {
      t.prefetch = false;
      run("/", null, false, 200, 0, total);
      run("/", "bytes=1928312-", false, 206, 1928312, total - 1928312);
      run("/", "bytes=11-1111111", false, 206, 11, 1111101);
      run("/", "bytes=-971", false, 206, total - 971, 971);
      run("/", "bytes=15728640-999999999", false, 206, 15728640, 190);
      run("/", null, true, 200, 0, total);
      run("/", "bytes=19999999-", false, 416, 0, 0);
      run("/", "bytes=10-2", false, 416, 0, 0);
      run("/cut", "bytes=0-2000000", false, 206, 0, 2000001);
      ok(cut.get() && t.errors.get() > 0);
      for (String path : new String[] {"/ignore", "/bad"}) {
        try {
          run(path, "bytes=0-100", false, 206, 0, 101);
          throw new AssertionError();
        } catch (IOException expected) {
        }
      }
      List<Future<?>> fs = new ArrayList<>();
      for (int n = 0; n < 3; n++)
        fs.add(
            exec.submit(
                () -> {
                  run("/", "bytes=21-5000020", false, 206, 21, 5000000);
                  return null;
                }));
      for (Future<?> f : fs) f.get(25, TimeUnit.SECONDS);
      ok(most.get() == 4 && t.high.get() == 4);
      ok(
          !Transfer.provider(
              new URL("https://unrelated.elfhosted.com/test"), "aiostreams.elfhosted.com"));
      ok(
          !Transfer.provider(
              new URL("https://stremthru.elfhosted.com.attacker.invalid/"),
              "aiostreams.elfhosted.com"));
      ok(
          !Transfer.provider(
              new URL("http://stremthru.elfhosted.com/"), "aiostreams.elfhosted.com"));
      System.out.println(
          "PASS ordering, seek, suffix, HEAD, 416, retry, refusal of invalid Content-Range and 200,"
              + " 3 readers with max "
              + most);
      t.prefetch = true;
      most.set(0);
      long meta = t.bytes.get();
      for (int pos : new int[] {0, 14000111, 7256519})
        run("/", "bytes=" + pos + "-" + (pos + 32767), false, 206, pos, 32768);
      ok(t.bytes.get() - meta == 3 * 32768);
      long prev = t.bytes.get();
      for (int i = 0; i < 147; i++) {
        int a = 81391 + i * 65536;
        run("/", "bytes=" + a + "-" + (a + 65535), false, 206, a, 65536);
      }
      ok(t.hits.get() >= 140 && most.get() == 4 && t.bytes.get() - prev < total);
      run("/", "bytes=112-500012", false, 206, 112, 499901);
      run("/", "bytes=-339", false, 206, total - 339, 339);
      t.clearWindow();
      System.out.println(
          "PASS 147 short ranges with 4 upstream requests in parallel, backward seek, EOF");
      Server web = new Server("https://test.example/secret/", "example", null, 0);
      try {
        JSONObject src =
            new JSONObject(
                "{\"streams\":[{\"url\":\"https://nexus-330.ceur.tb-cdn.st/secret\",\"name\":\"TB\"},{\"url\":\"https://test.example/token\"},{\"url\":\"http://127.0.0.1/bad\"},{\"url\":\"https://torbox.app.bad.test/\"}]}");
        String result = web.getSources("stream/movie/tt00000.json", u -> src);
        ok(
            !result.contains("secret")
                && !result.contains("token")
                && new JSONObject(result).getJSONArray("streams").length() == 2);
        ok(!Transfer.tor(new URL("https://torbox.app.bad.test/")));
        System.out.println("PASS source isolation and opaque playback URLs");
        web.base = "https://test.example/secret/\nhttps://second.example/secret/";
        String both = web.getSources("stream/movie/tt00000.json", u -> src);
        ok(both.contains("4× A") && both.contains("4× B") && !both.contains("secret"));
        ok(new JSONObject(both).getJSONArray("streams").length() == 3);
        String single =
            web.getSources(
                "stream/movie/tt00000.json",
                u -> {
                  if (u.contains("test.example")) throw new IOException();
                  return src;
                });
        ok(!single.contains("4× A") && single.contains("4× B"));
        System.out.println(
            "PASS distinct A+B results, one failed provider does not block the other");
      } finally {
        web.stop();
      }
      String route = Server.random();
      String prefix = "http://" + Server.HOST + "/" + route + "/manifest.json";
      String a = "https://one.example/secretA/manifest.json",
          b = "https://two.example/secretB/manifest.json";
      String[] saved = new String[2];
      Server remote =
          new Server(
              "",
              "",
              (src, key) -> {
                saved[0] = src;
                saved[1] = key;
              },
              0);
      try {
        Server.Lookup mock =
            u ->
                new JSONObject(
                    "{\"name\":\"AIOStreams |"
                        + " ElfHosted\",\"id\":\"aiostreams.test\",\"resources\":[\"stream\"]}");
        String path = "/" + route + "/stream/series/tt00001%3A1%3A2.json";
        new Thread(remote).start();
        ok(request(remote, path, "").startsWith("HTTP/1.1 404"));
        ok(remote.inspect(path) == null);
        remote.visible = true;
        remote.discover();
        remote.visible = false;
        ok(request(remote, path, "Origin: https://example.invalid\r\n").startsWith("HTTP/1.1 502"));
        ok(remote.found().isEmpty());
        ok(request(remote, path, "").endsWith("{\"streams\":[]}"));
        ok(remote.inspect("/wrong/manifest.json") == null);
        ok(remote.inspect("/" + route + "/anything") == null);
        ok(remote.inspect(path).equals("{\"streams\":[]}"));
        ok(remote.found().equals(route) && remote.base.isEmpty() && saved[0] == null);
        ok(remote.inspect("/" + Server.random() + "/manifest.json") == null);
        try {
          remote.importExisting(prefix, a, "", mock);
          throw new AssertionError();
        } catch (IOException expected) {
        }
        remote.cancelDiscovery();
        ok(remote.found().isEmpty() && remote.inspect(path) == null);
        remote.visible = true;
        remote.discover();
        ok(remote.inspect("/" + route + "/manifest.json").equals(Server.MANIFEST));
        ok(Server.address(remote.found()).equals(prefix));
        System.out.println("PASS opt-in discovery, no implicit save, cancel and competing routes");
        try {
          remote.importExisting(prefix, a, a, mock);
          throw new AssertionError();
        } catch (IOException expected) {
        }
        try {
          remote.importExisting(
              prefix,
              a,
              "",
              u -> new JSONObject("{\"id\":\"aiostreams\",\"resources\":[\"notstream\"]}"));
          throw new AssertionError();
        } catch (IOException expected) {
        }
        for (String bad :
            new String[] {
              prefix.replace("127.0.0.1", "example.org"),
              prefix + "?bad",
              prefix.replace(route, "abc"),
              prefix.replace("17641", "12345")
            }) {
          try {
            remote.importExisting(bad, a, b, mock);
            throw new AssertionError();
          } catch (IOException expected) {
          }
        }
        try {
          remote.importExisting(prefix, a, b, u -> u.equals(a) ? mock.fetch(u) : new JSONObject());
          throw new AssertionError();
        } catch (IOException expected) {
        }
        ok(saved[0] == null && remote.base.isEmpty());
        remote.importExisting(prefix.replace("http://", "stremio://"), a, b, mock);
        ok(!remote.searching() && remote.inspect(path) == null);
        ok(request(remote, "/" + route + "/manifest.json", "").endsWith(Server.MANIFEST));
        String status = request(remote, "/status", "");
        ok(!status.contains("secret") && !status.contains(route));
        System.out.println("PASS local HTTP discovery, browser origin guard and redacted status");
        ok(route.equals(remote.id) && route.equals(saved[1]) && remote.sources().length == 2);
        ok(saved[0].equals("https://one.example/secretA/\nhttps://two.example/secretB/"));
        try {
          remote.importExisting(prefix, a, "", mock);
          throw new AssertionError();
        } catch (IOException expected) {
        }
        System.out.println(
            "PASS second TV retains shared route, validates both sources, refuses overwrites");
      } finally {
        remote.stop();
      }
      Server first =
          new Server(
              "",
              "",
              (src, key) -> {
                saved[0] = src;
                saved[1] = key;
              },
              0);
      try {
        first.visible = true;
        first.importExisting(
            prefix,
            a,
            "",
            u -> new JSONObject("{\"id\":\"aiostreams\",\"resources\":[{\"name\":\"stream\"}]}"));
        ok(first.sources().length == 1 && saved[1].equals(route));
        first.discover();
        ok(!first.searching());
        System.out.println("PASS single provider, object resources and configured guard");
      } finally {
        first.stop();
      }
    } finally {
      host.stop(0);
      t.workers.shutdownNow();
      exec.shutdownNow();
    }
  }
}
