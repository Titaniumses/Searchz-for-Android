package app.searchbridge.browser;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import androidx.annotation.RequiresApi;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Saves context-menu images whose URLs do not provide a usable extension. */
@RequiresApi(Build.VERSION_CODES.Q)
final class ImageDownload {
    private static final long MAX_BYTES = 64L * 1024 * 1024;
    private static final long MAX_MILLIS = 90_000;
    private static final int CONNECT_TIMEOUT = 12_000;
    private static final int READ_TIMEOUT = 15_000;
    private static final int MAX_REDIRECTS = 5;
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(
            0, 1, 25, TimeUnit.SECONDS, new ArrayBlockingQueue<>(4));

    private ImageDownload() { }

    static boolean start(Context context, String url, String agent, String baseName) {
        Context app = context.getApplicationContext();
        try {
            WORKER.execute(() -> {
                int message = R.string.page_image_saved;
                try {
                    receive(app.getContentResolver(), url, agent, baseName);
                } catch (IOException | RuntimeException failed) {
                    message = R.string.download_failed;
                }
                int result = message;
                new Handler(Looper.getMainLooper()).post(
                        () -> Toast.makeText(app, result, Toast.LENGTH_SHORT).show());
            });
            return true;
        } catch (RejectedExecutionException full) {
            return false;
        }
    }

    private static void receive(ContentResolver resolver, String url, String agent, String baseName)
            throws IOException {
        URI target = BrowserData.webUri(url);
        long deadline = SystemClock.elapsedRealtime() + MAX_MILLIS;
        for (int attempt = 0; target != null && attempt <= MAX_REDIRECTS; attempt++) {
            checkDeadline(deadline);
            HttpURLConnection connection = (HttpURLConnection) target.toURL().openConnection();
            try {
                connection.setConnectTimeout(CONNECT_TIMEOUT);
                connection.setReadTimeout(READ_TIMEOUT);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                if (agent != null && !agent.isEmpty()) connection.setRequestProperty("User-Agent", agent);
                int status = connection.getResponseCode();
                if (status == HttpURLConnection.HTTP_OK) {
                    saveResponse(resolver, connection, baseName, deadline);
                    return;
                }
                if (status < 300 || status > 399) break;
                String location = connection.getHeaderField("Location");
                target = location == null ? null : BrowserData.webUri(target.resolve(location).toString());
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Image response unavailable");
    }

    private static void saveResponse(ContentResolver resolver, HttpURLConnection connection,
                                     String baseName, long deadline) throws IOException {
        String header = connection.getHeaderField("Content-Type");
        String mime = header == null ? "" : header.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        String extension = mime.startsWith("image/") ? MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) : null;
        if (extension == null || !extension.matches("[a-z0-9]{1,8}")
                || connection.getContentLengthLong() > MAX_BYTES) {
            throw new IOException("Unsupported image response");
        }
        ContentValues metadata = new ContentValues();
        metadata.put(MediaStore.Downloads.DISPLAY_NAME, baseName + "." + extension);
        metadata.put(MediaStore.Downloads.MIME_TYPE, mime);
        metadata.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        metadata.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri file = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), metadata);
        if (file == null) throw new IOException("Could not create image");
        boolean saved = false;
        try {
            try (InputStream input = connection.getInputStream(); OutputStream output = resolver.openOutputStream(file)) {
                if (output == null) throw new IOException("Could not open image destination");
                byte[] buffer = new byte[32 * 1024];
                long total = 0;
                int read;
                while ((read = input.read(buffer)) != -1) {
                    checkDeadline(deadline);
                    total += read;
                    if (total > MAX_BYTES) throw new IOException("Image too large");
                    output.write(buffer, 0, read);
                }
                if (total == 0) throw new IOException("Empty image");
            }
            ContentValues complete = new ContentValues();
            complete.put(MediaStore.Downloads.IS_PENDING, 0);
            saved = resolver.update(file, complete, null, null) == 1;
            if (!saved) throw new IOException("Could not publish image");
        } finally {
            if (!saved) resolver.delete(file, null, null);
        }
    }

    private static void checkDeadline(long deadline) throws IOException {
        if (SystemClock.elapsedRealtime() >= deadline) throw new IOException("Image download timed out");
    }
}
