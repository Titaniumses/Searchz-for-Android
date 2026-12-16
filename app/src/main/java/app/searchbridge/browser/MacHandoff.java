package app.searchbridge.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

final class MacHandoff implements AutoCloseable {
    private static final String PAIR_SCHEME = "searchz-handoff";
    private static final String LEGACY_PAIR_SCHEME = "search-handoff";
    private static final String VERSION = "search-link-v1";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BYTES = 16;
    private static final int MAX_BODY = 16000;
    private static final int B64_FLAGS = Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP;
    private static final Pattern CODE = Pattern.compile(
            "search-link-v1:(\\d{1,3}(?:\\.\\d{1,3}){3}):([1-9]\\d{0,4}):([A-Za-z0-9_-]{43})");
    private static final Pattern LINK = Pattern.compile(
            "(?:" + PAIR_SCHEME + "|" + LEGACY_PAIR_SCHEME
                    + ")://pair\\?v=1&host=([0-9.]{7,15})&port=([1-9][0-9]{0,4})&key=([A-Za-z0-9_-]{43})");

    private static final Pattern ENVELOPE = Pattern.compile("[A-Za-z0-9_-]+");
    private final SharedPreferences preferences;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final SecureRandom random = new SecureRandom();
    private Pair pair;
    private boolean busy;
    private volatile boolean closed;
    private volatile Socket connection;

    record Pair(String host, int port, byte[] key) {
        String code() { return VERSION + ":" + host + ":" + port + ":" + encode(key); }
    }

    record Result(String status, String url, String title) {
        boolean connected() { return !status.equals("error"); }
    }

    MacHandoff(Context context) {
        preferences = savedPairing(context);
        pair = parseCode(preferences.getString("pair", ""));
    }

    private static SharedPreferences savedPairing(Context context) {
        return context.getSharedPreferences("mac_handoff", Context.MODE_PRIVATE);
    }

    static boolean hasSavedPairing(Context context) {
        return savedPairing(context).contains("pair");
    }

    Pair pair() { return pair; }

    void setPair(Pair pair) {
        this.pair = pair;
        if (pair == null) preferences.edit().remove("pair").apply();
        else preferences.edit().putString("pair", pair.code()).apply();
    }

    boolean receive(Pair peer, Consumer<Result> completion) {
        return request(peer, "receive", null, null, completion);
    }

    boolean current(Pair peer, Consumer<Result> completion) {
        return request(peer, "current", null, null, completion);
    }

    boolean send(String url, String title, Consumer<Result> completion) {
        return validUrl(url) && request(pair, "send", url, fittedTitle(title), completion);
    }

    static boolean isPairScheme(String scheme) {
        return PAIR_SCHEME.equals(scheme) || LEGACY_PAIR_SCHEME.equals(scheme);
    }

    static Pair parseCode(String raw) {
        if (raw == null || raw.length() > 160) return null;
        String input = raw.trim();
        var link = LINK.matcher(input);
        if (link.matches()) {
            input = VERSION + ":" + link.group(1) + ":" + link.group(2) + ":" + link.group(3);
        }
        var match = CODE.matcher(input);
        if (!match.matches()) return null;
        String[] parts = match.group(1).split("\\.");
        int[] ip = new int[4];
        for (int i = 0; i < ip.length; i++) {
            ip[i] = Integer.parseInt(parts[i]);
            if (ip[i] > 255 || !parts[i].equals(Integer.toString(ip[i]))) return null;
        }
        boolean local = ip[0] == 10 || ip[0] == 172 && ip[1] >= 16 && ip[1] <= 31
                || ip[0] == 192 && ip[1] == 168
                || ip[0] == 169 && ip[1] == 254 && ip[2] > 0 && ip[2] < 255;
        int port = Integer.parseInt(match.group(2));
        if (!local || port > 65535) return null;
        byte[] key = Base64.decode(match.group(3), B64_FLAGS);
        return key.length == 32 && encode(key).equals(match.group(3))
                ? new Pair(match.group(1), port, key) : null;
    }

    static boolean validUrl(String url) {
        if (url == null || url.length() > 4096 || url.getBytes(StandardCharsets.UTF_8).length > 4096) {
            return false;
        }
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && uri.getHost() != null && uri.getRawUserInfo() == null
                    && uri.getPort() <= 65535;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private boolean request(Pair peer, String operation, String url, String title,
                            Consumer<Result> completion) {
        if (closed || busy || peer == null) return false;
        busy = true;
        worker.execute(() -> {
            Result reply;
            try {
                reply = exchange(peer, operation, url, title);
            } catch (Exception ex) {
                reply = new Result("error", null, null);
            }
            Result result = reply;
            if (!closed) main.post(() -> {
                if (closed) return;
                busy = false;
                completion.accept(result);
            });
        });
        return true;
    }

    private Result exchange(Pair peer, String operation, String url, String title) throws Exception {
        String path = "/v1/" + operation;
        JSONObject request = new JSONObject().put("op", operation)
                .put("ts", System.currentTimeMillis() / 1000);
        if (url != null) request.put("url", url).put("title", title);
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        byte[] cipher = crypt(Cipher.ENCRYPT_MODE, peer, nonce, aad("request", path),
                request.toString().getBytes(StandardCharsets.UTF_8));
        byte[] envelope = Arrays.copyOf(nonce, NONCE_BYTES + cipher.length);
        System.arraycopy(cipher, 0, envelope, NONCE_BYTES, cipher.length);
        byte[] body = encode(envelope).getBytes(StandardCharsets.US_ASCII);

        Socket transport = new Socket();
        connection = transport;
        try (transport) {
            if (closed) throw new IOException();
            transport.connect(new InetSocketAddress(peer.host(), peer.port()), 2500);
            long deadline = SystemClock.elapsedRealtime() + 3500;
            OutputStream output = transport.getOutputStream();
            String header = "POST " + path + " HTTP/1.1\r\nHost: " + peer.host() + ":" + peer.port()
                    + "\r\nConnection: close\r\nContent-Type: text/plain\r\nContent-Length: " + body.length
                    + "\r\n\r\n";
            output.write(header.getBytes(StandardCharsets.US_ASCII));
            output.write(body);
            InputStream input = new BufferedInputStream(transport.getInputStream());
            String packet = readPacket(transport, input, deadline);
            if (!ENVELOPE.matcher(packet).matches()) throw new IOException();
            byte[] response = Base64.decode(packet, B64_FLAGS);
            if (response.length < NONCE_BYTES + TAG_BYTES) throw new IOException();
            byte[] decoded = crypt(Cipher.DECRYPT_MODE, peer, Arrays.copyOf(response, NONCE_BYTES),
                    aad("response", path) + "\n" + encode(nonce),
                    Arrays.copyOfRange(response, NONCE_BYTES, response.length));
            JSONObject json = new JSONObject(new String(decoded, StandardCharsets.UTF_8));
            String status = json.getString("status");
            if (operation.equals("receive") || operation.equals("current")) {
                if (status.equals("page")) {
                    String link = json.getString("url");
                    if (!validUrl(link)) throw new IOException();
                    return new Result(status, link, fittedTitle(json.optString("title")));
                }
                if (!status.equals("empty")) throw new IOException();
            } else if (!status.equals("ok") && !status.equals("busy") && !status.equals("invalid")) {
                throw new IOException();
            }
            return new Result(status, null, null);
        } finally {
            connection = null;
        }
    }

    private static String readPacket(Socket connection, InputStream input, long deadline) throws IOException {
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        int tail = 0;
        while (tail != 0x0d0a0d0a && header.size() < 2048) {
            long left = deadline - SystemClock.elapsedRealtime();
            if (left <= 0) throw new IOException();
            connection.setSoTimeout((int) left);
            int next = input.read();
            if (next < 0) throw new IOException();
            header.write(next);
            tail = (tail << 8) | next;
        }
        if (tail != 0x0d0a0d0a) throw new IOException();
        String[] lines = new String(header.toByteArray(), StandardCharsets.US_ASCII).split("\r\n");
        if (lines.length < 2 || !lines[0].startsWith("HTTP/1.1 200 ")) throw new IOException();
        int length = -1;
        for (int i = 1; i < lines.length; i++) {
            int separator = lines[i].indexOf(':');
            if (separator <= 0) throw new IOException();
            String name = lines[i].substring(0, separator);
            if (name.equalsIgnoreCase("transfer-encoding")) throw new IOException();
            if (name.equalsIgnoreCase("content-length")) {
                if (length >= 0) throw new IOException();
                length = Integer.parseInt(lines[i].substring(separator + 1).trim());
                if (length < NONCE_BYTES + TAG_BYTES || length > MAX_BODY) throw new IOException();
            }
        }
        if (length < 0) throw new IOException();
        byte[] body = new byte[length];
        int offset = 0;
        while (offset < length) {
            long left = deadline - SystemClock.elapsedRealtime();
            if (left <= 0) throw new IOException();
            connection.setSoTimeout((int) left);
            int read = input.read(body, offset, length - offset);
            if (read < 0) throw new IOException();
            offset += read;
        }
        return new String(body, StandardCharsets.US_ASCII);
    }

    private static byte[] crypt(int mode, Pair pair, byte[] nonce, String binding, byte[] payload)
            throws Exception {
        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(mode, new SecretKeySpec(pair.key(), "AES"), new GCMParameterSpec(TAG_BYTES * 8, nonce));
        aes.updateAAD(binding.getBytes(StandardCharsets.UTF_8));
        return aes.doFinal(payload);
    }

    private static String fittedTitle(String title) {
        if (title == null) return "";
        int end = 0;
        int bytes = 0;
        while (end < title.length()) {
            int point = title.codePointAt(end);
            bytes += point <= 0x7f ? 1 : point <= 0x7ff ? 2 : point <= 0xffff ? 3 : 4;
            if (bytes > 512) break;
            end += Character.charCount(point);
        }
        return title.substring(0, end);
    }

    private static String aad(String direction, String path) {
        return VERSION + "\n" + direction + "\nPOST\n" + path;
    }

    private static String encode(byte[] bytes) {
        return Base64.encodeToString(bytes, B64_FLAGS);
    }

    @Override public void close() {
        closed = true;
        Socket current = connection;
        if (current != null) {
            try { current.close(); } catch (IOException ignored) { }
        }
        worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
    }
}
