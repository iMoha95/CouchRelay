package app.couchrelay.tv;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.regex.*;

final class Transfer {
  static final int M = 1024 * 1024;
  static final Pattern cr = Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)", Pattern.CASE_INSENSITIVE);
  static final Pattern range = Pattern.compile("bytes=(\\d*)-(\\d*)", Pattern.CASE_INSENSITIVE);
  static final Semaphore permits = new Semaphore(4, true);
  final ExecutorService workers = Executors.newFixedThreadPool(4);
  final AtomicInteger active = new AtomicInteger(),
      high = new AtomicInteger(),
      errors = new AtomicInteger();
  final AtomicLong bytes = new AtomicLong(), delivered = new AtomicLong();
  final int block;
  final boolean fixture;
  volatile String state = "Ready";

  static String kind(URL u, String origin) {
    String h = u.getHost().toLowerCase(Locale.ROOT);
    if (tor(u)) return h.endsWith("torbox.app") ? "TorBox" : "TB-CDN";
    if (h.equals(origin)) return "Addon";
    if (h.equals("stremthru.elfhosted.com")) return "StremThru";
    if (h.endsWith(".real-debrid.com")) return "RD";
    if (h.endsWith(".premiumize.me")) return "PM";
    if (h.matches(".*\\.tb-cdn\\.[a-z]{2,8}"))
      return "TB-CDN." + h.substring(h.lastIndexOf('.') + 1);
    return "Other";
  }

  static boolean provider(URL u, String origin) throws Exception {
    if (origin.isEmpty()
        || !u.getProtocol().equals("https")
        || u.getUserInfo() != null
        || (u.getPort() != -1 && u.getPort() != 443)) return false;
    String host = u.getHost().toLowerCase(Locale.ROOT);
    if (host.equals(origin)) return true;
    if (origin.endsWith(".elfhosted.com") && host.equals("stremthru.elfhosted.com")) {
      Server.valid(u);
      return true;
    }
    return false;
  }

  // Reuse only the most recent validated file across player probes and seeks.
  static final class Media {
    volatile long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
    final URL src, url;
    final long size;
    final String type, tag;

    Media(URL src, URL url, long size, String type, String tag) {
      this.src = src;
      this.url = url;
      this.size = size;
      this.type = type;
      this.tag = tag;
    }
  }

  volatile Media lastFile;
  final LinkedHashMap<Long, Session.Part> window = new LinkedHashMap<>();
  final AtomicInteger hits = new AtomicInteger(), misses = new AtomicInteger();
  volatile boolean prefetch = true;
  String windowKey = "";
  long anchor;
  String previousSource = "";
  final ArrayDeque<Long> expectedOffsets = new ArrayDeque<>();
  final ArrayDeque<String> diagnostics = new ArrayDeque<>();

  synchronized String ranges() {
    return String.join(" ", diagnostics);
  }

  synchronized boolean sequential(URL src, long first, long last, long size) {
    String key = src.toExternalForm();
    if (!previousSource.equals(key)) {
      expectedOffsets.clear();
      previousSource = key;
    }
    long len = last - first + 1;
    boolean near = false;
    for (long end : expectedOffsets)
      if (Math.abs(first - end) <= 65536) {
        near = true;
        break;
      }
    // Never start a window for the initial format probe, tail indexes or sparse reads.
    boolean use =
        prefetch
            && len >= 65536
            && size - first >= block
            && (near || (first > 0 && len >= 4L * block && last < size - 1));
    if (len >= 65536) {
      expectedOffsets.addLast(last + 1);
      if (expectedOffsets.size() > 10) expectedOffsets.removeFirst();
    }
    if (diagnostics.size() >= 12) diagnostics.removeFirst();
    diagnostics.addLast((first / 1024) + "+" + ((len + 1023) / 1024) + (use ? "p" : "d"));
    return use;
  }

  Session.Part piece(URL url, long size, String tag, long at) throws Exception {
    synchronized (window) {
      String key = url.toExternalForm() + "\n" + size + "\n" + tag;
      if (!key.equals(windowKey)
          || at < anchor
          || window.isEmpty()
          || !window.containsKey(at - (at - anchor) % block)) {
        clearWindow();
        windowKey = key;
        anchor = at;
      }
      long start = at - (at - anchor) % block;
      Session.Part requested = window.get(start);
      if (requested != null && requested.error == null) {
        hits.incrementAndGet();
        if (at - start < block / 2) return requested;
      } else misses.incrementAndGet();
      long ahead = at - start >= block / 2 ? 4 : 3;
      Iterator<Map.Entry<Long, Session.Part>> iterator = window.entrySet().iterator();
      while (iterator.hasNext()) {
        Map.Entry<Long, Session.Part> e = iterator.next();
        if (e.getValue().error != null
            || e.getKey() < start - block
            || e.getKey() > start + ahead * block) {
          iterator.remove();
          e.getValue().retire();
        }
      }
      for (long next = start; next < size && next <= start + ahead * block; next += block) {
        if (window.containsKey(next)) continue;
        Session fetch = new Session();
        fetch.committed = true;
        fetch.etag = tag;
        window.put(
            next, fetch.new Part(url, next, Math.min(size - 1, next + block - 1), size, true));
      }
      return window.get(start);
    }
  }

  void clearWindow() {
    synchronized (window) {
      for (Session.Part p : window.values()) p.retire();
      window.clear();
    }
  }

  volatile long started;

  Transfer(int block, boolean fixture) {
    this.block = block;
    this.fixture = fixture;
  }

  static boolean tor(URL url) {
    String h = url.getHost().toLowerCase(Locale.ROOT);
    return "https".equals(url.getProtocol())
        && url.getUserInfo() == null
        && (url.getPort() == -1 || url.getPort() == 443)
        && h.matches("([a-z0-9-]+\\.)*(torbox\\.app|tb-cdn\\.(st|earth|pw|net|com))");
  }

  static void check(boolean ok) throws IOException {
    if (!ok) throw new IOException("Invalid upstream response");
  }

  static void send(OutputStream out, int status, String type, long count, String extra)
      throws IOException {
    String reason =
        status == 206
            ? "Partial Content"
            : status == 200 ? "OK" : status == 416 ? "Range Not Satisfiable" : "Error";
    out.write(
        ("HTTP/1.1 "
                + status
                + " "
                + reason
                + "\r\nContent-Type: "
                + type
                + "\r\nContent-Length: "
                + count
                + "\r\nCache-Control: no-store\r\nConnection: close\r\n"
                + extra
                + "\r\n")
            .getBytes("US-ASCII"));
    out.flush();
  }

  final class Session {
    volatile boolean cancelled;
    final Set<HttpURLConnection> open =
        Collections.newSetFromMap(new ConcurrentHashMap<HttpURLConnection, Boolean>());
    final List<Future<?>> futures = new ArrayList<>();
    volatile String etag;
    volatile boolean committed;
    String trace = "";

    void cancel() {
      cancelled = true;
      synchronized (futures) {
        for (Future<?> f : futures) f.cancel(true);
      }
      for (HttpURLConnection c : open) c.disconnect();
    }

    void live() throws IOException {
      if (cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    HttpURLConnection get(URL url, long a, long b, String origin) throws Exception {
      for (int i = 0; i < 7; i++) {
        live();
        if (!origin.isEmpty() || !committed) state = trace + kind(url, origin);
        check(tor(url) || provider(url, origin) || (fixture && url.getHost().equals("127.0.0.1")));
        HttpURLConnection c = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
        open.add(c);
        try {
          c.setConnectTimeout(7000);
          c.setReadTimeout(12000);
          c.setInstanceFollowRedirects(false);
          c.setUseCaches(false);
          c.setRequestProperty("Accept-Encoding", "identity");
          c.setRequestProperty("Range", "bytes=" + a + "-" + b);
          if (etag != null) c.setRequestProperty("If-Match", etag);
          int code = c.getResponseCode();
          if (!committed) {
            trace += kind(url, origin) + " " + code + " ";
            state = trace;
          }
          if (code == 301 || code == 302 || code == 307 || code == 308 || code == 303) {
            if (tor(url)) origin = "";
            url = new URL(url, c.getHeaderField("Location"));
            release(c);
            continue;
          }
          check(fixture || tor(url));
          return c;
        } catch (Exception bad) {
          release(c);
          throw bad;
        }
      }
      throw new IOException("Redirect limit");
    }

    void release(HttpURLConnection c) {
      if (c != null) {
        open.remove(c);
        c.disconnect();
      }
    }

    long validate(HttpURLConnection c, long a, long b, long size) throws IOException {
      check(c.getResponseCode() == 206);
      Matcher m = cr.matcher(String.valueOf(c.getHeaderField("Content-Range")));
      check(m.matches());
      long n = Long.parseLong(m.group(3)), end = Math.min(n - 1, b);
      check(
          n > 0
              && a < n
              && (size < 0 || size == n)
              && Long.parseLong(m.group(1)) == a
              && Long.parseLong(m.group(2)) == end);
      check(c.getContentLengthLong() < 0 || c.getContentLengthLong() == end - a + 1);
      String tag = c.getHeaderField("ETag");
      if (etag != null && tag != null) check(tag.equals(etag));
      return n;
    }

    final class Part implements Callable<Void> {
      final long start, end, size;
      final URL url;
      final BlockingQueue<byte[]> queue;
      final byte[][] pages;
      volatile Exception error;
      volatile boolean finished;
      Future<?> future;

      Part(URL url, long start, long end, long size) throws IOException {
        this(url, start, end, size, false);
      }

      Part(URL url, long start, long end, long size, boolean cache) throws IOException {
        this.start = start;
        this.end = end;
        this.size = size;
        this.url = url;
        queue = new ArrayBlockingQueue<>(1 + block / 65536);
        pages = cache ? new byte[1 + (int) ((end - start) / 65536)][] : null;
        synchronized (futures) {
          live();
          future = workers.submit(this);
          futures.add(future);
        }
      }

      void retire() {
        if (!finished) Session.this.cancel();
        synchronized (this) {
          notifyAll();
        }
      }

      synchronized byte[] await(int page) throws Exception {
        while (pages[page] == null) {
          if (error != null) throw error;
          if (finished || cancelled) throw new EOFException();
          wait(500);
        }
        return pages[page];
      }

      public Void call() {
        try {
          long at = start;
          for (int attempt = 0; at <= end; attempt++) {
            live();
            permits.acquire();
            int now = active.incrementAndGet();
            high.accumulateAndGet(now, Math::max);
            HttpURLConnection c = null;
            try {
              c = get(url, at, end, "");
              validate(c, at, end, size);
              try (DataInputStream in = new DataInputStream(c.getInputStream())) {
                while (at <= end) {
                  live();
                  byte[] data = new byte[(int) Math.min(65536L, end - at + 1)];
                  in.readFully(data);
                  bytes.addAndGet(data.length);
                  if (pages == null) queue.put(data);
                  else
                    synchronized (this) {
                      pages[(int) ((at - start) / 65536)] = data;
                      notifyAll();
                    }
                  at += data.length;
                }
              }
            } catch (IOException ex) {
              live();
              errors.incrementAndGet();
              if (attempt >= 1) throw ex;
            } finally {
              release(c);
              active.decrementAndGet();
              permits.release();
            }
          }
        } catch (Exception e) {
          error = e;
        } finally {
          finished = true;
          synchronized (this) {
            notifyAll();
          }
        }
        return null;
      }

      void drain(OutputStream out) throws Exception {
        long n = end - start + 1;
        while (n > 0) {
          live();
          byte[] buf = queue.poll(250, TimeUnit.MILLISECONDS);
          if (buf == null) {
            if (finished && queue.isEmpty()) {
              if (error != null) throw error;
              throw new EOFException();
            }
            continue;
          }
          out.write(buf);
          delivered.addAndGet(buf.length);
          n -= buf.length;
        }
        synchronized (futures) {
          futures.remove(future);
        }
      }
    }

    void stream(URL source, String origin, String request, boolean head, OutputStream out)
        throws Exception {
      long first = 0, last = Long.MAX_VALUE, suffix = 0;
      if (request != null) {
        Matcher m = range.matcher(request.trim());
        try {
          check(m.matches());
          if (m.group(1).isEmpty()) {
            suffix = Long.parseLong(m.group(2));
            check(suffix > 0);
          } else {
            first = Long.parseLong(m.group(1));
            if (!m.group(2).isEmpty()) last = Long.parseLong(m.group(2));
            check(first <= last);
          }
        } catch (Exception bad) {
          committed = true;
          send(out, 416, "text/plain", 0, "");
          return;
        }
      }
      long size;
      String type;
      URL resolved;
      Media file = lastFile;
      if ((!fixture || prefetch)
          && file != null
          && file.src.toExternalForm().equals(source.toExternalForm())
          && file.until > System.nanoTime()) {
        file.until = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
        size = file.size;
        resolved = file.url;
        type = file.type;
        etag = file.tag;
      } else {
        permits.acquire();
        HttpURLConnection c = null;
        try {
          c = get(source, 0, 65535, origin);
          size = validate(c, 0, 65535, -1);
          resolved = c.getURL();
          String t = c.getContentType();
          type =
              t != null && t.matches("(video|audio)/[a-zA-Z0-9.+_-]+")
                  ? t
                  : "application/octet-stream";
          String tag = c.getHeaderField("ETag");
          if (tag != null && tag.startsWith("\"")) etag = tag;
          try (DataInputStream in = new DataInputStream(c.getInputStream())) {
            in.readFully(new byte[(int) Math.min(size, 65536)]);
          }
          if (!fixture || prefetch) lastFile = new Media(source, resolved, size, type, etag);
        } finally {
          release(c);
          permits.release();
        }
      }
      if (suffix > 0) first = Math.max(0, size - suffix);
      last = Math.min(last, size - 1);
      committed = true;
      if (first >= size) {
        send(out, 416, "text/plain", 0, "Content-Range: bytes */" + size + "\r\n");
        return;
      }
      send(
          out,
          request == null ? 200 : 206,
          type,
          last - first + 1,
          "Accept-Ranges: bytes\r\n"
              + (request == null
                  ? ""
                  : "Content-Range: bytes " + first + "-" + last + "/" + size + "\r\n"));
      if (head) return;
      boolean progressive = prefetch && last - first + 1 >= 4L * block;
      boolean coordinated = sequential(source, first, last, size);
      if (coordinated || progressive) {
        long cursor = first;
        if (!coordinated) {
          long prefixEnd = first + Math.min(block, 512 * 1024) - 1;
          new Part(resolved, first, prefixEnd, size).drain(out);
          cursor = prefixEnd + 1;
        }
        while (cursor <= last) {
          live();
          Part p = piece(resolved, size, etag, cursor);
          int page = (int) ((cursor - p.start) / 65536);
          int offset = (int) ((cursor - p.start) % 65536);
          byte[] data = p.await(page);
          int n = (int) Math.min(last - cursor + 1, data.length - offset);
          out.write(data, offset, n);
          delivered.addAndGet(n);
          cursor += n;
        }
        out.flush();
        return;
      }
      Deque<Part> q = new ArrayDeque<>();
      long next = first;
      try {
        while (next <= last || !q.isEmpty()) {
          while (q.size() < ((prefetch && request != null) ? 1 : 4) && next <= last) {
            long end = next + Math.min(block - 1, last - next);
            q.addLast(new Part(resolved, next, end, size));
            next = end + 1;
          }
          q.removeFirst().drain(out);
        }
        out.flush();
      } finally {
        cancel();
      }
    }
  }
}
