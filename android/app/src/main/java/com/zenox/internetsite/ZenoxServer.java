package com.zenox.internetsite;

import java.io.*;
import java.net.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;

/** Telefonun içinde çalışan küçük yerel sunucu: arayüz, dosya yükleme ve sayfa proxy'si. */
public class ZenoxServer {
    public interface Assets { InputStream open(String name) throws IOException; }

    private static final String UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36";
    private static final Pattern META = Pattern.compile("<meta[^>]+http-equiv=[\"']?(content-security|x-frame)[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern HEAD = Pattern.compile("<head[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final String INJ = """
<script>addEventListener('click',e=>{var a=e.target.closest&&e.target.closest('a[href]');if(a&&!/^(javascript|#|mailto)/.test(a.getAttribute('href'))){e.preventDefault();location.href='/proxy?u='+encodeURIComponent(a.href)}},true);
addEventListener('submit',e=>{var f=e.target;if((f.method||'get').toLowerCase()=='get'){e.preventDefault();var u=new URL(f.action||location.href);new FormData(f).forEach((v,k)=>u.searchParams.set(k,v));location.href='/proxy?u='+encodeURIComponent(u)}},true);
parent.postMessage({t:'nav',url:@@U@@,title:document.title},'*');addEventListener('load',()=>parent.postMessage({t:'nav',url:@@U@@,title:document.title},'*'))</script>""";

    private final File dir;
    private final Assets assets;
    private ServerSocket ss;
    public int port;

    public ZenoxServer(File dir, Assets assets) { this.dir = dir; this.assets = assets; }

    public void start() throws IOException {
        dir.mkdirs();
        InetAddress lo = InetAddress.getByName("127.0.0.1");
        try { ss = new ServerSocket(8080, 50, lo); } catch (IOException e) { ss = new ServerSocket(0, 50, lo); }
        port = ss.getLocalPort();
        Thread t = new Thread(() -> {
            while (!ss.isClosed()) {
                try {
                    Socket s = ss.accept();
                    Thread h = new Thread(() -> handle(s));
                    h.setDaemon(true);
                    h.start();
                } catch (IOException e) { break; }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    public void stop() { try { ss.close(); } catch (Exception e) { } }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        boolean any = false;
        while ((c = in.read()) != -1) {
            any = true;
            if (c == '\n') break;
            if (c != '\r') b.write(c);
        }
        return any ? b.toString("UTF-8") : null;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int r;
        while ((r = in.read(buf)) > 0) o.write(buf, 0, r);
        in.close();
        return o.toByteArray();
    }

    private void handle(Socket s) {
        try (Socket sock = s) {
            sock.setSoTimeout(60000);
            InputStream in = new BufferedInputStream(sock.getInputStream());
            OutputStream out = new BufferedOutputStream(sock.getOutputStream());
            String line = readLine(in);
            if (line == null) return;
            String[] p = line.split(" ");
            if (p.length < 2) return;
            Map<String, String> h = new HashMap<>();
            String l;
            while ((l = readLine(in)) != null && !l.isEmpty()) {
                int i = l.indexOf(':');
                if (i > 0) h.put(l.substring(0, i).trim().toLowerCase(), l.substring(i + 1).trim());
            }
            String path = p[1], query = "";
            int qi = path.indexOf('?');
            if (qi >= 0) { query = path.substring(qi + 1); path = path.substring(0, qi); }
            route(p[0], path, parseQuery(query), h, in, out);
            out.flush();
        } catch (Exception e) { }
    }

    private static Map<String, String> parseQuery(String q) {
        Map<String, String> m = new HashMap<>();
        for (String kv : q.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) {
                try { m.put(kv.substring(0, i), URLDecoder.decode(kv.substring(i + 1), "UTF-8")); } catch (Exception e) { }
            }
        }
        return m;
    }

    private static String safe(String n) {
        n = n.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1);
        return (n.isEmpty() || n.equals("..") || n.equals(".")) ? "file" : n;
    }

    private static String mime(String n) {
        n = n.toLowerCase();
        if (n.endsWith(".html") || n.endsWith(".htm")) return "text/html; charset=utf-8";
        if (n.endsWith(".js")) return "text/javascript; charset=utf-8";
        if (n.endsWith(".css")) return "text/css; charset=utf-8";
        if (n.endsWith(".json")) return "application/json";
        if (n.endsWith(".txt")) return "text/plain; charset=utf-8";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".webm")) return "video/webm";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        return "application/octet-stream";
    }

    private static void head(OutputStream out, int code, String ct, long len) throws IOException {
        String st = code == 200 ? "OK" : code == 404 ? "Not Found" : "Error";
        out.write(("HTTP/1.1 " + code + " " + st + "\r\nContent-Type: " + ct + "\r\nContent-Length: " + len + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
    }

    private static void send(OutputStream out, int code, String ct, byte[] b) throws IOException {
        head(out, code, ct, b.length);
        out.write(b);
    }

    private static String jsonStr(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c == '<') b.append("\\u003c");
            else if (c < 32) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    private void route(String m, String path, Map<String, String> q, Map<String, String> h, InputStream in, OutputStream out) throws IOException {
        if (m.equals("POST") && path.equals("/upload")) {
            String name = safe(URLDecoder.decode(h.getOrDefault("x-name", "file"), "UTF-8"));
            long left = Long.parseLong(h.getOrDefault("content-length", "0"));
            try (FileOutputStream f = new FileOutputStream(new File(dir, name))) {
                byte[] buf = new byte[65536];
                while (left > 0) {
                    int r = in.read(buf, 0, (int) Math.min(buf.length, left));
                    if (r < 0) break;
                    f.write(buf, 0, r);
                    left -= r;
                }
            }
            send(out, 200, "text/plain", "ok".getBytes());
            return;
        }
        if (path.equals("/") || path.equals("/index.html")) {
            send(out, 200, "text/html; charset=utf-8", readAll(assets.open("index.html")));
            return;
        }
        if (path.equals("/list")) {
            String[] names = dir.list();
            if (names == null) names = new String[0];
            Arrays.sort(names);
            StringBuilder b = new StringBuilder("[");
            for (int i = 0; i < names.length; i++) { if (i > 0) b.append(','); b.append(jsonStr(names[i])); }
            send(out, 200, "application/json", b.append(']').toString().getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (path.equals("/del")) {
            String n = q.get("n");
            if (n != null) new File(dir, safe(n)).delete();
            send(out, 200, "text/plain", "ok".getBytes());
            return;
        }
        if (path.equals("/proxy")) { proxy(q.get("u"), out); return; }
        if (path.startsWith("/apps/")) {
            String n = safe(URLDecoder.decode(path.substring(6).replace("+", "%2B"), "UTF-8"));
            File f = new File(dir, n);
            if (f.isFile()) {
                head(out, 200, mime(n), f.length());
                try (FileInputStream fi = new FileInputStream(f)) {
                    byte[] buf = new byte[65536];
                    int r;
                    while ((r = fi.read(buf)) > 0) out.write(buf, 0, r);
                }
                return;
            }
        }
        send(out, 404, "text/plain", "404".getBytes());
    }

    private static boolean isHttp(String u) {
        String l = u.toLowerCase();
        return l.startsWith("http://") || l.startsWith("https://");
    }

    private void proxy(String u, OutputStream out) throws IOException {
        byte[] b;
        String ct = "text/html", fin;
        try {
            if (u == null || !isHttp(u)) throw new IOException("gecersiz adres");
            String cur = u;
            HttpURLConnection c = null;
            for (int i = 0; i < 6; i++) {
                c = (HttpURLConnection) new URL(cur).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(20000);
                c.setRequestProperty("User-Agent", UA);
                c.setRequestProperty("Accept-Language", "tr,en");
                int code = c.getResponseCode();
                String loc = c.getHeaderField("Location");
                if (code >= 300 && code < 400 && loc != null) {
                    cur = new URL(new URL(cur), loc).toString();
                    if (!isHttp(cur)) throw new IOException("gecersiz yonlendirme");
                    c.disconnect();
                    continue;
                }
                break;
            }
            fin = cur;
            InputStream is = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
            b = is == null ? new byte[0] : readAll(is);
            String t = c.getContentType();
            if (t != null) ct = t;
        } catch (Exception e) {
            send(out, 200, "text/plain; charset=utf-8", ("Hata: " + e).getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (ct.toLowerCase().contains("text/html")) {
            Charset cs = StandardCharsets.UTF_8;
            Matcher cm = Pattern.compile("charset=[\"']?([\\w-]+)", Pattern.CASE_INSENSITIVE).matcher(ct);
            if (!cm.find()) {
                String sniff = new String(b, 0, Math.min(b.length, 2048), StandardCharsets.ISO_8859_1);
                cm = Pattern.compile("charset=[\"']?([\\w-]+)", Pattern.CASE_INSENSITIVE).matcher(sniff);
                cm.find();
            }
            try { cs = Charset.forName(cm.group(1)); } catch (Exception e) { }
            String s = META.matcher(new String(b, cs)).replaceAll("");
            String inj = "<base href=\"" + fin.replace("\"", "%22") + "\">" + INJ.replace("@@U@@", jsonStr(fin));
            Matcher hm = HEAD.matcher(s);
            s = hm.find() ? s.substring(0, hm.end()) + inj + s.substring(hm.end()) : inj + s;
            b = s.getBytes(StandardCharsets.UTF_8);
            ct = "text/html; charset=utf-8";
        }
        send(out, 200, ct, b);
    }
}
