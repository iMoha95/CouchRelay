package app.couchrelay.tv;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

final class Server implements Runnable {
  static final int PORT = 17641;
  static final String HOST = "127.0.0.1:" + PORT;
  static final String MANIFEST =
      "{\"id\":\"tv.couchrelay.local\",\"name\":\"CouchRelay"
          + " 4x\",\"version\":\"0.2.0\",\"description\":\"On-device relay for Android"
          + " TV\",\"resources\":[\"stream\"],\"types\":[\"movie\",\"series\"],\"catalogs\":[],\"idPrefixes\":[\"tt\"]}";
  static final String SAMPLE = "https://nexus-330.ceur.tb-cdn.st/dld/100MB.bin";

  static String random() {
    byte[] bytes = new byte[16];
    new SecureRandom().nextBytes(bytes);
    StringBuilder s = new StringBuilder();
    for (byte b : bytes) s.append(String.format(Locale.US, "%02x", b & 255));
    return s.toString();
  }

  interface Save {
    void write(String url, String id) throws Exception;
  }

  final Save save;
  volatile String base, id;
  volatile boolean visible;
  private volatile long discoveryUntil;
  private volatile String candidate = "";
  private static final String STREAM =
      "stream/(movie|series)/tt[0-9]{4,12}(:[0-9]{1,5}){0,2}\\.json";

  // Discovery accepts only the opaque path from the local Stremio request.
  // Never serve a source, contact an upstream or persist anything until the user confirms.
  synchronized void discover() {
    if (!base.isEmpty() || socket.isClosed()) return;
    candidate = "";
    discoveryUntil = System.nanoTime() + TimeUnit.MINUTES.toNanos(5);
  }

  synchronized void cancelDiscovery() {
    discoveryUntil = 0;
    candidate = "";
  }

  boolean searching() {
    return base.isEmpty()
        && !socket.isClosed()
        && discoveryUntil != 0
        && System.nanoTime() < discoveryUntil;
  }

  String found() {
    return searching() ? candidate : "";
  }

  synchronized String inspect(String path) {
    if (!searching() || !path.matches("/[a-f0-9]{32}/.*")) return null;
    String key = path.substring(1, 33);
    String resource = path.substring(34).replaceAll("(?i)%3a", ":");
    boolean manifest = resource.equals("manifest.json");
    if (!manifest && !resource.matches(STREAM)) return null;
    if (candidate.isEmpty()) candidate = key;
    if (!candidate.equals(key)) return null;
    return manifest ? MANIFEST : "{\"streams\":[]}";
  }

  static String address(String key) {
    return "http://" + HOST + "/" + key + "/manifest.json";
  }

  volatile String result = "Idle";
  volatile int requests;
  volatile int manifestReads;
  volatile String sourceCounts = "–";
  final ExecutorService lookups = Executors.newFixedThreadPool(4);
  volatile boolean testing;
  final Map<String, URL> links =
      Collections.synchronizedMap(
          new LinkedHashMap<String, URL>(256, .75f, true) {
            protected boolean removeEldestEntry(Map.Entry<String, URL> e) {
              return size() > 512;
            }
          });
  final Transfer transfer = new Transfer(8 * Transfer.M, false);
  final ThreadPoolExecutor pool =
      new ThreadPoolExecutor(0, 8, 30, TimeUnit.SECONDS, new SynchronousQueue<Runnable>());
  final ServerSocket socket;
  final Set<Socket> clients = Collections.newSetFromMap(new ConcurrentHashMap<Socket, Boolean>());

  Server(String base, String id, Save save) throws Exception {
    this(base, id, save, PORT);
  }

  Server(String base, String id, Save save, int port) throws Exception {
    this.base = base;
    this.id = id;
    this.save = save;
    socket = new ServerSocket();
    socket.setReuseAddress(true);
    socket.bind(new InetSocketAddress("127.0.0.1", port), 8);
  }

  public void run() {
    while (!socket.isClosed())
      try {
        Socket c = socket.accept();
        clients.add(c);
        try {
          pool.execute(() -> handle(c));
        } catch (RejectedExecutionException e) {
          clients.remove(c);
          c.close();
        }
      } catch (IOException ignored) {
      }
  }

  void stop() {
    try {
      socket.close();
    } catch (Exception ignored) {
    }
    for (Socket c : clients)
      try {
        c.close();
      } catch (Exception ignored) {
      }
    pool.shutdownNow();
    lookups.shutdownNow();
    transfer.clearWindow();
    transfer.workers.shutdownNow();
    links.clear();
  }

  static String read(InputStream in, int max) throws Exception {
    ByteArrayOutputStream b = new ByteArrayOutputStream();
    byte[] buf = new byte[16384];
    int n;
    while ((n = in.read(buf)) != -1) {
      Transfer.check(b.size() + n <= max);
      b.write(buf, 0, n);
    }
    return b.toString("UTF-8");
  }

  static void valid(URL u) throws Exception {
    Transfer.check(
        "https".equals(u.getProtocol())
            && u.getUserInfo() == null
            && u.getPort() == -1
            && u.getRef() == null
            && u.getHost().matches("(?i)[a-z0-9.-]+\\.[a-z]{2,}")
            && !u.getHost().toLowerCase(Locale.ROOT).endsWith(".local"));
    for (InetAddress a : InetAddress.getAllByName(u.getHost()))
      Transfer.check(
          !a.isSiteLocalAddress()
              && !a.isLoopbackAddress()
              && !a.isLinkLocalAddress()
              && !a.isAnyLocalAddress()
              && !a.isMulticastAddress()
              && (a.getAddress()[0] & 254) != 252);
  }

  static JSONObject json(URL u) throws Exception {
    valid(u);
    HttpURLConnection c = (HttpURLConnection) u.openConnection(Proxy.NO_PROXY);
    try {
      c.setConnectTimeout(6000);
      c.setReadTimeout(22000);
      c.setInstanceFollowRedirects(false);
      c.setUseCaches(false);
      c.setRequestProperty("Accept", "application/json");
      c.setRequestProperty("User-Agent", "CouchRelay/0.2.0");
      Transfer.check(c.getResponseCode() == 200);
      try (InputStream in = c.getInputStream()) {
        return new JSONObject(read(in, 3 * Transfer.M));
      }
    } finally {
      c.disconnect();
    }
  }

  static String parseLink(String value) throws Exception {
    String link = value.trim().replaceFirst("^stremio://", "https://");
    Transfer.check(
        link.length() <= 8192
            && link.matches("[!-~]+")
            && link.endsWith("/manifest.json")
            && !link.matches(".*[\\s\\\\].*"));
    URL u = new URL(link);
    Transfer.check(
        u.getQuery() == null
            && "https".equals(u.getProtocol())
            && u.getUserInfo() == null
            && u.getPort() == -1
            && u.getRef() == null);
    return link.substring(0, link.length() - "manifest.json".length());
  }

  static String sharedId(String local) throws Exception {
    String path = local.trim().replaceFirst("^stremio://", "http://");
    String prefix = "http://" + HOST + "/";
    Transfer.check(
        path.startsWith(prefix)
            && path.endsWith("/manifest.json")
            && path.length() == prefix.length() + 32 + 14);
    String route = path.substring(prefix.length(), prefix.length() + 32);
    Transfer.check(route.matches("[a-f0-9]{32}"));
    return route;
  }

  synchronized void importExisting(String local, String a, String b, Lookup lookup)
      throws Exception {
    Transfer.check(visible && base.isEmpty() && !testing && !socket.isClosed());
    String route = sharedId(local);
    String[] values = b.trim().isEmpty() ? new String[] {a} : new String[] {a, b};
    configure(values, route, lookup);
    cancelDiscovery();
  }

  private void configure(String[] values, String key, Lookup lookup) throws Exception {
    LinkedHashSet<String> roots = new LinkedHashSet<>();
    for (int i = 0; i < values.length; i++) {
      result = "Checking AIOStreams " + (i + 1);
      String b = parseLink(values[i]);
      Transfer.check(roots.add(b));
      JSONObject data = lookup.fetch(b + "manifest.json");
      JSONArray resources = data.optJSONArray("resources");
      Transfer.check(resources != null);
      boolean supports = false;
      for (int j = 0; j < resources.length(); j++) {
        Object resource = resources.get(j);
        if ("stream".equals(resource)
            || (resource instanceof JSONObject
                && "stream".equals(((JSONObject) resource).optString("name")))) supports = true;
      }
      Transfer.check(data.has("id") && supports);
      Transfer.check(
          (data.optString("name") + " " + data.optString("id"))
              .toLowerCase(Locale.ROOT)
              .contains("aiostreams"));
    }
    Transfer.check(visible && !socket.isClosed());
    String b = String.join("\n", roots);
    save.write(b, key);
    id = key;
    base = b;
    result = "AIOStreams ready: " + roots.size();
  }

  String[] sources() {
    return base.isEmpty() ? new String[0] : base.split("\n");
  }

  JSONArray rewriteOne(JSONObject data, String root, String label) throws Exception {
    JSONArray list = data.getJSONArray("streams"), filtered = new JSONArray();
    for (int j = 0; j < list.length() && filtered.length() < 150; j++) {
      JSONObject s = list.optJSONObject(j);
      if (s == null) continue;
      URL url;
      try {
        url = new URL(s.getString("url"));
      } catch (Exception ignored) {
        continue;
      }
      if (!Transfer.tor(url)
          && !(url.getProtocol().equals("https")
              && url.getHost().equals(new URL(root).getHost())
              && url.getPort() == -1
              && url.getUserInfo() == null)) continue;
      JSONObject hints = s.optJSONObject("behaviorHints");
      if (hints != null && hints.has("proxyHeaders")) continue;
      String key = random();
      links.put(key, url);
      JSONObject item = new JSONObject(), h = new JSONObject();
      item.put("name", "4× " + label + " · " + s.optString("name", "TorBox"));
      for (String k : new String[] {"title", "description"})
        if (s.has(k)) item.put(k, s.getString(k));
      h.put("notWebReady", true);
      if (hints != null) {
        if (hints.has("bingeGroup"))
          h.put("bingeGroup", "relay-" + label + "-" + hints.getString("bingeGroup"));
        for (String k : new String[] {"filename", "videoSize", "videoHash"})
          if (hints.has(k)) h.put(k, hints.get(k));
      }
      item.put("behaviorHints", h);
      item.put("url", "http://" + HOST + "/play/" + key);
      filtered.put(item);
    }
    return filtered;
  }

  interface Lookup {
    JSONObject fetch(String url) throws Exception;
  }

  String getSources(String part, Lookup lookup) throws Exception {
    String[] roots = sources();
    List<Future<JSONArray>> jobs = new ArrayList<>();
    for (int i = 0; i < roots.length; i++) {
      final String label = i == 0 ? "A" : "B", root = roots[i];
      jobs.add(lookups.submit(() -> rewriteOne(lookup.fetch(root + part), root, label)));
    }
    long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(24);
    JSONArray merged = new JSONArray();
    StringJoiner counts = new StringJoiner("   ");
    for (int i = 0; i < jobs.size(); i++) {
      Future<JSONArray> job = jobs.get(i);
      String name = i == 0 ? "A" : "B";
      try {
        JSONArray arr = job.get(Math.max(0, until - System.nanoTime()), TimeUnit.NANOSECONDS);
        for (int j = 0; j < arr.length(); j++) merged.put(arr.get(j));
        counts.add(name + " " + arr.length());
      } catch (Exception e) {
        job.cancel(true);
        counts.add(name + " failed");
      }
    }
    sourceCounts = counts.toString();
    result = "Sources: " + sourceCounts;
    return new JSONObject().put("streams", merged).toString();
  }

  static String line(InputStream in) throws IOException {
    StringBuilder s = new StringBuilder();
    while (s.length() < 8192) {
      int c = in.read();
      if (c < 0) throw new EOFException();
      if (c == 10) return s.toString();
      if (c != 13) s.append((char) c);
    }
    throw new IOException();
  }

  static void reply(OutputStream out, int code, String body, boolean head) throws IOException {
    byte[] b = body.getBytes(StandardCharsets.UTF_8);
    Transfer.send(out, code, "application/json", b.length, "");
    if (!head) out.write(b);
  }

  void handle(Socket client) {
    Transfer.Session sess = null;
    try (Socket c = client) {
      c.setSoTimeout(6000);
      BufferedInputStream in = new BufferedInputStream(c.getInputStream());
      OutputStream out = c.getOutputStream();
      try {
        String[] r = line(in).split(" ");
        String path = r[1].split("\\?", 2)[0];
        Map<String, String> hdr = new HashMap<>();
        for (int i = 0; i < 64; i++) {
          String l = line(in);
          if (l.isEmpty()) break;
          int k = l.indexOf(':');
          Transfer.check(k > 0 && i < 63);
          hdr.put(l.substring(0, k).toLowerCase(Locale.ROOT), l.substring(k + 1).trim());
        }
        Transfer.check(HOST.equals(hdr.get("host")) && !hdr.containsKey("transfer-encoding"));
        boolean head = "HEAD".equals(r[0]);
        String prefix = base.isEmpty() ? "" : "/" + id + "/";
        if (!prefix.isEmpty() && path.equals(prefix + "manifest.json") && "OPTIONS".equals(r[0])) {
          Transfer.send(
              out,
              200,
              "text/plain",
              0,
              "Access-Control-Allow-Origin: *\r\n"
                  + "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n"
                  + "Access-Control-Allow-Private-Network: true\r\n"
                  + "Access-Control-Allow-Headers: content-type, accept\r\n");
          return;
        }
        if (!prefix.isEmpty()
            && path.equals(prefix + "manifest.json")
            && (head || "GET".equals(r[0]))) {
          manifestReads++;
          byte[] meta = MANIFEST.getBytes(StandardCharsets.UTF_8);
          Transfer.send(
              out, 200, "application/json", meta.length, "Access-Control-Allow-Origin: *\r\n");
          if (!head) out.write(meta);
          return;
        }
        Transfer.check(!hdr.containsKey("origin"));
        Transfer.check(head || "GET".equals(r[0]));
        if (base.isEmpty() && !head) {
          String response = inspect(path);
          if (response != null) {
            reply(out, 200, response, false);
            return;
          }
        }
        if (path.equals("/status")) {
          reply(out, 200, status().toString(), head);
          return;
        }
        if (!prefix.isEmpty() && path.startsWith(prefix)) {
          String part = path.substring(prefix.length()).replaceAll("(?i)%3a", ":");
          if (part.matches(STREAM)) {
            result = "Fetching sources";
            reply(out, 200, getSources(part, u -> json(new URL(u))), head);
            return;
          }
        }
        if (path.startsWith("/play/")) {
          URL url = links.get(path.substring(6));
          if (url != null && !testing) {
            sess = transfer.new Session();
            if (!head) {
              requests++;
              result = "Playback";
              transfer.started = System.nanoTime();
            }
            sess.stream(url, Transfer.tor(url) ? "" : url.getHost(), hdr.get("range"), head, out);
            return;
          }
        }
        reply(out, 404, "{}", head);
      } catch (Exception e) {
        if (sess == null || !sess.committed) {
          if (sess != null) result = "Source: " + e.getClass().getSimpleName();
          else if ("Fetching sources".equals(result)) result = "Source lookup failed";
          reply(out, 502, "{}", false);
        }
      }
    } catch (Exception ignored) {
    } finally {
      if (sess != null) sess.cancel();
      clients.remove(client);
    }
  }

  JSONObject status() throws Exception {
    return new JSONObject()
        .put("configured", !base.isEmpty())
        .put("state", result)
        .put("plays", requests)
        .put("sources", sources().length)
        .put("counts", sourceCounts)
        .put("manifests", manifestReads)
        .put("route", transfer.state)
        .put("hits", transfer.hits.get())
        .put("misses", transfer.misses.get())
        .put("ranges", transfer.ranges())
        .put("active", transfer.active.get())
        .put("peak", transfer.high.get())
        .put("retries", transfer.errors.get())
        .put("received", transfer.bytes.get())
        .put("sent", transfer.delivered.get());
  }

  synchronized void bench() {
    if (testing || transfer.active.get() > 0) return;
    testing = true;
    new Thread(
            () -> {
              try {
                long[] rates = new long[2];
                for (int i = 0; i < 2; i++) {
                  int n = i == 0 ? 16 : 64;
                  result = i == 0 ? "Testing 1 connection" : "Testing 4 connections";
                  Transfer test = new Transfer(i == 0 ? 16 * Transfer.M : 8 * Transfer.M, false);
                  test.prefetch = false;
                  Transfer.Session job = test.new Session();
                  try {
                    long t = System.nanoTime();
                    job.stream(
                        new URL(SAMPLE),
                        "",
                        "bytes=0-" + (n * Transfer.M - 1),
                        false,
                        new OutputStream() {
                          public void write(int x) {}

                          public void write(byte[] b, int start, int len) {}
                        });
                    rates[i] = Math.round(test.delivered.get() * 8000.0 / (System.nanoTime() - t));
                    Transfer.check(
                        test.delivered.get() == n * Transfer.M
                            && test.high.get() == (i == 0 ? 1 : 4));
                  } finally {
                    job.cancel();
                    test.workers.shutdownNow();
                  }
                }
                result = "Test Mbps  1x = " + rates[0] + "   4x = " + rates[1];
              } catch (Exception err) {
                result = "Test failed: " + err.getClass().getSimpleName();
              } finally {
                testing = false;
              }
            })
        .start();
  }
}
