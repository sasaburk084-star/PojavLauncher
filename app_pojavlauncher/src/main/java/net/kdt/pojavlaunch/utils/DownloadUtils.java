package net.kdt.pojavlaunch.utils;

import android.util.Log;

import androidx.annotation.Nullable;

import java.io.*;
import java.net.*;
import java.nio.charset.*;
import java.util.concurrent.Callable;

import net.kdt.pojavlaunch.*;
import org.apache.commons.io.*;

@SuppressWarnings("IOStreamConstructor")
public class DownloadUtils {
    public static final String USER_AGENT = Tools.APP_NAME + "/" + BuildConfig.VERSION_NAME;
    private static final int TIME_OUT = 30000;
    private static final int MAX_DOWNLOAD_ATTEMPTS = 3;
    private static final long RETRY_BACKOFF_MS = 800L;

    public static void download(String url, OutputStream os) throws IOException {
        download(new URL(url), os);
    }

    public static void download(URL url, OutputStream os) throws IOException {
        InputStream is = null;
        try {
            // System.out.println("Connecting: " + url.toString());
            HttpURLConnection conn = openConnection(url);
            conn.setDoInput(true);
            conn.connect();
            int responseCode = conn.getResponseCode();
            if (!isSuccessful(responseCode)) {
                throw new IOException("Server returned HTTP " + responseCode
                        + " (" + conn.getResponseMessage() + ") for " + url);
            }
            is = conn.getInputStream();
            IOUtils.copy(is, os);
        } catch (IOException e) {
            throw new IOException("Unable to download from " + url, e);
        } finally {
            closeQuietly(is);
        }
    }

    public static String downloadString(String url) throws IOException {
        IOException lastException = null;
        for (int attempt = 1; attempt <= MAX_DOWNLOAD_ATTEMPTS; attempt++) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try {
                download(url, bos);
                bos.close();
                return new String(bos.toByteArray(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                lastException = e;
                logRetry("string", url, attempt, e);
                if (attempt < MAX_DOWNLOAD_ATTEMPTS) sleepQuietly(RETRY_BACKOFF_MS * attempt);
            }
        }
        throw new IOException("Unable to download string from " + url
                + " after " + MAX_DOWNLOAD_ATTEMPTS + " attempts", lastException);
    }

    public static void downloadFile(String url, File out) throws IOException {
        FileUtils.ensureParentDirectory(out);
        IOException lastException = null;
        for (int attempt = 1; attempt <= MAX_DOWNLOAD_ATTEMPTS; attempt++) {
            try (FileOutputStream fileOutputStream = new FileOutputStream(out)) {
                download(url, fileOutputStream);
                return;
            } catch (IOException e) {
                lastException = e;
                logRetry("file", url, attempt, e);
                if (attempt < MAX_DOWNLOAD_ATTEMPTS) sleepQuietly(RETRY_BACKOFF_MS * attempt);
            }
        }
        throw new IOException("Unable to download " + url
                + " after " + MAX_DOWNLOAD_ATTEMPTS + " attempts", lastException);
    }

    public static void downloadFileMonitored(String urlInput, File outputFile, @Nullable byte[] buffer,
                                             Tools.DownloaderFeedback monitor) throws IOException {
        FileUtils.ensureParentDirectory(outputFile);
        if (buffer == null) buffer = new byte[65535];

        IOException lastException = null;
        for (int attempt = 1; attempt <= MAX_DOWNLOAD_ATTEMPTS; attempt++) {
            try {
                downloadFileMonitoredOnce(urlInput, outputFile, buffer, monitor);
                return;
            } catch (IOException e) {
                lastException = e;
                logRetry("monitored file", urlInput, attempt, e);
                if (attempt < MAX_DOWNLOAD_ATTEMPTS) sleepQuietly(RETRY_BACKOFF_MS * attempt);
            }
        }
        throw new IOException("Unable to download from " + urlInput
                + " after " + MAX_DOWNLOAD_ATTEMPTS + " attempts", lastException);
    }

    private static void downloadFileMonitoredOnce(String urlInput, File outputFile, byte[] buffer,
                                                  Tools.DownloaderFeedback monitor) throws IOException {
        HttpURLConnection conn = openConnection(new URL(urlInput));
        try {
            int responseCode = conn.getResponseCode();
            if (!isSuccessful(responseCode)) {
                throw new IOException("Server returned HTTP " + responseCode
                        + " (" + conn.getResponseMessage() + ") for " + urlInput);
            }
            int length = conn.getContentLength();
            // Reset the reported progress so that a retry does not double-count already
            // downloaded bytes in the feedback counters. Only reset when we know the size,
            // so unknown-length downloads don't report a bogus max.
            if (length > 0) monitor.updateProgress(0, length);
            try (InputStream readStr = conn.getInputStream();
                 FileOutputStream fos = new FileOutputStream(outputFile)) {
                int current;
                int overall = 0;
                while ((current = readStr.read(buffer)) != -1) {
                    overall += current;
                    // Clamp to the declared size: a wrong/inflated Content-Length must not
                    // push the progress percentage above 100%.
                    int reported = (length > 0) ? Math.min(overall, length) : overall;
                    fos.write(buffer, 0, current);
                    monitor.updateProgress(reported, length);
                }
            }
        } finally {
            conn.disconnect();
        }
    }

    public static <T> T downloadStringCached(String url, String cacheName, ParseCallback<T> parseCallback) throws IOException, ParseException{
        File cacheDestination = new File(Tools.DIR_CACHE, "string_cache/"+cacheName);
        if(cacheDestination.isFile() &&
                cacheDestination.canRead() &&
                System.currentTimeMillis() < (cacheDestination.lastModified() + 86400000)) {
            try {
                String cachedString = Tools.read(new FileInputStream(cacheDestination));
                return parseCallback.process(cachedString);
            }catch(IOException e) {
                Log.i("DownloadUtils", "Failed to read the cached file", e);
            }catch (ParseException e) {
                Log.i("DownloadUtils", "Failed to parse the cached file", e);
            }
        }
        String urlContent = DownloadUtils.downloadString(url);
        // if we download the file and fail parsing it, we will yeet outta there
        // and not cache the unparseable sting. We will return this after trying to save the downloaded
        // string into cache
        T parseResult = parseCallback.process(urlContent);

        boolean tryWriteCache;
        if(cacheDestination.exists()) {
            tryWriteCache = cacheDestination.canWrite();
        } else {
            tryWriteCache = FileUtils.ensureParentDirectorySilently(cacheDestination);
        }

        if(tryWriteCache) try {
            Tools.write(cacheDestination.getAbsolutePath(), urlContent);
        }catch(IOException e) {
            Log.i("DownloadUtils", "Failed to cache the string", e);
        }
        return parseResult;
    }

    private static <T> T downloadFile(Callable<T> downloadFunction) throws IOException{
        try {
            return downloadFunction.call();
        } catch (IOException e){
            throw e;
        }
        catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static boolean verifyFile(File file, String sha1) {
        return file.exists() && Tools.compareSHA1(file, sha1);
    }

    public static <T> T ensureSha1(File outputFile, @Nullable String sha1, Callable<T> downloadFunction) throws IOException {
        // Skip if needed
        if(sha1 == null) {
            // If the file exists and we don't know it's SHA1, don't try to redownload it.
            if(outputFile.exists()) return null;
            else return downloadFile(downloadFunction);
        }

        int attempts = 0;
        boolean fileOkay = verifyFile(outputFile, sha1);
        T result = null;
        while (attempts < 5 && !fileOkay){
            attempts++;
            downloadFile(downloadFunction);
            fileOkay = verifyFile(outputFile, sha1);
        }
        if(!fileOkay) throw new SHA1VerificationException("SHA1 verifcation failed after 5 download attempts");
        return result;
    }

    /**
     * Get the content length for a given URL.
     * @param url the URL to get the length for
     * @return the length in bytes or -1 if not available
     * @throws IOException if an I/O error occurs.
     */
    public static long getContentLength(String url) throws IOException {
        IOException lastException = null;
        for (int attempt = 1; attempt <= MAX_DOWNLOAD_ATTEMPTS; attempt++) {
            try {
                return getContentLengthOnce(url);
            } catch (IOException e) {
                lastException = e;
                logRetry("content length", url, attempt, e);
                if (attempt < MAX_DOWNLOAD_ATTEMPTS) sleepQuietly(RETRY_BACKOFF_MS * attempt);
            }
        }
        throw new IOException("Unable to get content length from " + url
                + " after " + MAX_DOWNLOAD_ATTEMPTS + " attempts", lastException);
    }

    private static long getContentLengthOnce(String url) throws IOException {
        HttpURLConnection urlConnection = openConnection(new URL(url));
        try {
            urlConnection.setRequestMethod("HEAD");
            urlConnection.setDoOutput(false);
            urlConnection.connect();
            int responseCode = urlConnection.getResponseCode();
            if (isSuccessful(responseCode)) return urlConnection.getContentLength();
            Log.w("DownloadUtils", "HEAD " + url + " returned HTTP " + responseCode);
            return -1;
        } finally {
            urlConnection.disconnect();
        }
    }

    /**
     * Open an HTTP(S) connection with the launcher's User-Agent, generous timeouts and
     * automatic redirect following. The connection is not connected yet.
     */
    private static HttpURLConnection openConnection(URL url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestProperty("User-Agent", USER_AGENT);
        // Ask for an uncompressed body so that getContentLength()/progress math stays accurate.
        conn.setRequestProperty("Accept-Encoding", "identity");
        conn.setConnectTimeout(TIME_OUT);
        conn.setReadTimeout(TIME_OUT);
        conn.setInstanceFollowRedirects(true);
        conn.setDoInput(true);
        return conn;
    }

    private static boolean isSuccessful(int responseCode) {
        return responseCode >= 200 && responseCode <= 299;
    }

    private static void logRetry(String what, String url, int attempt, IOException e) {
        Log.w("DownloadUtils", "Download attempt " + attempt + "/" + MAX_DOWNLOAD_ATTEMPTS
                + " failed for " + what + " " + url + ": " + e.getMessage(), e);
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void closeQuietly(Closeable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public interface ParseCallback<T> {
        T process(String input) throws ParseException;
    }
    public static class ParseException extends Exception {
        public ParseException(Exception e) {
            super(e);
        }
    }

    public static class SHA1VerificationException extends IOException {
        public SHA1VerificationException(String message) {
            super(message);
        }
    }
}
