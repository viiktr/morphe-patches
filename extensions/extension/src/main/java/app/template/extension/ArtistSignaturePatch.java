package app.template.extension;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.util.Log;
import android.util.LruCache;
import android.widget.TextView;

import com.caverock.androidsvg.SVG;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Artist page title artwork: Apple Music artist logo, then handwritten signature,
 * then the original YouTube Music text remains untouched.
 *
 * Signature response parsing follows the API contract mirrored by BitChord's
 * ArtistSignatureRepository (GPL-3.0): https://github.com/kushagrasinghx/BitChord
 */
@SuppressWarnings("unused")
public final class ArtistSignaturePatch {

    private static final String TAG = "ArtistSignaturePatch";
    private static final String SIGNATURE_API = "https://artistsignature.velixir.run";
    private static final String APPLE_SEARCH = "https://itunes.apple.com/search?entity=musicArtist&limit=5&term=";
    private static final int MAX_ART_WIDTH = 1000;

    private static final class Art {
        final Bitmap bitmap;
        final boolean tint;
        Art(Bitmap bitmap, boolean tint) {
            this.bitmap = bitmap;
            this.tint = tint;
        }
    }

    private static final class Candidate {
        final String url;
        final String format;
        final int score;
        final long area;
        Candidate(String url, String format, int score, long area) {
            this.url = url;
            this.format = format;
            this.score = score;
            this.area = area;
        }
    }

    private static final LruCache<String, Art> CACHE = new LruCache<>(32);
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<TextView, Long> VIEW_GENERATIONS = new WeakHashMap<>();
    private static long nextGeneration = 0;

    private ArtistSignaturePatch() { }

    public static void onArtistTitle(TextView view, CharSequence title) {
        if (view == null || title == null || title.length() == 0) {
            Log.d(TAG, "Skipped lookup: title view or text is empty");
            return;
        }

        final String artist = title.toString();
        final long generation = nextGeneration(view);
        view.setContentDescription(artist);
        Log.d(TAG, "Title lookup started for: " + artist);

        EXECUTOR.execute(() -> {
            Art art = CACHE.get(artist);
            if (art != null) {
                Log.d(TAG, "Cache hit for: " + artist + (art.bitmap == null ? " (no artwork)" : " (artwork)"));
            } else {
                Log.d(TAG, "Cache miss for: " + artist);
                boolean failed = false;

                try {
                    Log.d(TAG, "Apple lookup started for: " + artist);
                    art = appleLogo(artist);
                    Log.d(TAG, art == null ? "Apple lookup: no unique logo for " + artist : "Apple lookup: logo found for " + artist);
                } catch (Exception e) {
                    failed = true;
                    Log.w(TAG, "Apple lookup failed for " + artist, e);
                }

                if (art == null) {
                    try {
                        Log.d(TAG, "Signature lookup started for: " + artist);
                        art = signature(artist);
                        Log.d(TAG, art == null ? "Signature lookup: no signature for " + artist : "Signature lookup: signature found for " + artist);
                    } catch (Exception e) {
                        failed = true;
                        Log.w(TAG, "Signature lookup failed for " + artist, e);
                    }
                }

                if (art == null) art = new Art(null, false);
                if (!failed) {
                    CACHE.put(artist, art);
                    Log.d(TAG, "Cached settled lookup for: " + artist);
                }
            }

            final Art result = art;
            if (result.bitmap != null) {
                MAIN.post(() -> apply(view, artist, generation, result));
            } else {
                Log.d(TAG, "Keeping original title text for: " + artist);
            }
        });
    }

    private static synchronized long nextGeneration(TextView view) {
        long generation = ++nextGeneration;
        VIEW_GENERATIONS.put(view, generation);
        return generation;
    }

    private static synchronized boolean isCurrentGeneration(TextView view, long generation) {
        Long current = VIEW_GENERATIONS.get(view);
        return current != null && current == generation;
    }

    // ---- Apple Music artist title logo ----

    private static Art appleLogo(String artist) throws Exception {
        String searchUrl = APPLE_SEARCH + URLEncoder.encode(artist, "UTF-8");
        JSONArray results = new JSONObject(text(searchUrl)).optJSONArray("results");
        if (results == null) {
            Log.d(TAG, "Apple search returned no results array for: " + artist);
            return null;
        }

        String wanted = normalizeName(artist);
        String page = null;
        for (int i = 0; i < results.length(); i++) {
            JSONObject result = results.optJSONObject(i);
            if (result == null || !normalizeName(result.optString("artistName")).equals(wanted)) continue;
            String candidate = result.optString("artistLinkUrl").split("\\?")[0];
            if (candidate.isEmpty()) {
                long artistId = result.optLong("artistId");
                if (artistId > 0) candidate = "https://music.apple.com/us/artist/" + artistId;
            }
            if (candidate.isEmpty()) continue;
            if (page != null) {
                Log.w(TAG, "Apple search is ambiguous for artist name: " + artist);
                return null;
            }
            page = candidate;
        }
        if (page == null) {
            Log.d(TAG, "Apple search found no exact artist-name match for: " + artist);
            return null;
        }

        Log.d(TAG, "Fetching Apple artist page for: " + artist);
        String html = text(page);
        int marker = html.indexOf("id=\"serialized-server-data\"");
        if (marker < 0) {
            Log.d(TAG, "Apple artist page has no serialized-server-data for: " + artist);
            return null;
        }
        int start = html.indexOf('>', marker) + 1;
        int end = html.indexOf("</script>", start);
        if (start <= 0 || end < 0) {
            Log.w(TAG, "Apple artist page has malformed serialized data for: " + artist);
            return null;
        }

        JSONObject header = findHeader(new JSONObject(
                "{\"d\":" + html.substring(start, end) + "}"));
        if (header == null) {
            Log.d(TAG, "Apple artist page has no artist header for: " + artist);
            return null;
        }
        JSONObject logo = header.optJSONObject("artistLogo");
        JSONObject dictionary = logo == null ? null : logo.optJSONObject("dictionary");
        if (dictionary == null) {
            Log.d(TAG, "Apple artist has no title logo: " + artist);
            return null;
        }

        int width = dictionary.optInt("width");
        int height = dictionary.optInt("height");
        String template = dictionary.optString("url");
        if (width <= 0 || height <= 0 || !template.contains("{w}")) {
            Log.w(TAG, "Apple artist logo metadata is incomplete for: " + artist);
            return null;
        }

        String imageUrl = fillAppleUrl(template, MAX_ART_WIDTH, Math.max(1, MAX_ART_WIDTH * height / width), "png");
        byte[] data = bytes(imageUrl);
        Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
        if (bitmap == null) {
            Log.w(TAG, "Apple artist logo image could not be decoded for: " + artist);
            return null;
        }
        return new Art(bitmap, false);
    }

    private static JSONObject findHeader(Object node) {
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            if (object.has("artistLogo")) return object;
            for (Iterator<String> keys = object.keys(); keys.hasNext();) {
                JSONObject found = findHeader(object.opt(keys.next()));
                if (found != null) return found;
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                JSONObject found = findHeader(array.opt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String fillAppleUrl(String template, int width, int height, String format) {
        return template.replace("{w}", String.valueOf(width))
                .replace("{h}", String.valueOf(height))
                .replace("{c}", "bb")
                .replace("{f}", format);
    }

    // ---- Handwritten signature fallback ----

    private static Art signature(String artist) throws Exception {
        String endpoint = SIGNATURE_API + "/v1/signatures?artist=" + URLEncoder.encode(artist, "UTF-8");
        JSONObject root = new JSONObject(text(endpoint));
        if (!root.has("signatures") && root.has("matches")) {
            Log.w(TAG, "Signature API reports an ambiguous artist name: " + artist);
            return null;
        }
        JSONArray signatures = root.optJSONArray("signatures");
        if (signatures == null || signatures.length() == 0) {
            Log.d(TAG, "Signature API returned no signatures for: " + artist);
            return null;
        }

        Candidate best = null;
        for (int i = 0; i < signatures.length(); i++) {
            JSONObject item = signatures.optJSONObject(i);
            if (item == null) continue;
            String url = extractSignatureUrl(item);
            if (url == null) continue;
            String format = extractSignatureFormat(item, url);
            Candidate candidate = new Candidate(url, format, signatureScore(item, format), signatureArea(item));
            if (best == null || candidate.score > best.score ||
                    (candidate.score == best.score && candidate.area > best.area)) {
                best = candidate;
            }
        }
        if (best == null) {
            Log.w(TAG, "Signature API response had no usable asset URL for: " + artist);
            return null;
        }

        Log.d(TAG, "Downloading signature asset for: " + artist + " (format=" + best.format + ")");
        byte[] data = bytes(best.url);
        boolean isSvg = "svg".equals(best.format) || best.url.split("\\?")[0].toLowerCase(Locale.ROOT).endsWith(".svg");
        Bitmap bitmap;
        if (isSvg) {
            SVG svg = SVG.getFromString(new String(data, StandardCharsets.UTF_8));
            RectF box = svg.getDocumentViewBox();
            float width = box != null ? box.width() : svg.getDocumentWidth();
            float height = box != null ? box.height() : svg.getDocumentHeight();
            if (width <= 0 || height <= 0) {
                Log.w(TAG, "Signature SVG has invalid dimensions for: " + artist);
                return null;
            }
            if (box == null) svg.setDocumentViewBox(0, 0, width, height);
            int outputHeight = Math.max(1, Math.min(3000, Math.round(MAX_ART_WIDTH * height / width)));
            svg.setDocumentWidth("100%");
            svg.setDocumentHeight("100%");
            bitmap = Bitmap.createBitmap(MAX_ART_WIDTH, outputHeight, Bitmap.Config.ARGB_8888);
            svg.renderToCanvas(new Canvas(bitmap));
        } else {
            bitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
        }
        if (bitmap == null) {
            Log.w(TAG, "Signature asset could not be decoded for: " + artist);
            return null;
        }
        return new Art(bitmap, isSvg);
    }

    private static String extractSignatureUrl(JSONObject signature) {
        JSONObject asset = signature.optJSONObject("asset");
        if (asset != null) {
            String url = asset.optString("url");
            if (url.startsWith("http")) return url;
        }
        String assetString = signature.optString("asset");
        if (assetString.startsWith("http")) return assetString;
        String url = signature.optString("url");
        if (url.startsWith("http")) return url;
        url = signature.optString("original_url");
        if (url.startsWith("http")) return url;
        url = signature.optString("originalUrl");
        return url.startsWith("http") ? url : null;
    }

    private static String extractSignatureFormat(JSONObject signature, String url) {
        JSONObject asset = signature.optJSONObject("asset");
        String format = asset == null ? "" : asset.optString("format");
        if (format.isEmpty()) format = signature.optString("format");
        if (format.isEmpty()) {
            String path = url.split("\\?")[0];
            format = path.substring(path.lastIndexOf('.') + 1);
        }
        return format.toLowerCase(Locale.ROOT);
    }

    private static int signatureScore(JSONObject signature, String format) {
        JSONObject license = signature.optJSONObject("license");
        String status = license == null ? "" : license.optString("status").toLowerCase(Locale.ROOT);
        int licenseScore = "known".equals(status) ? 2 : ("requires_review".equals(status) ? 1 : 0);
        int formatScore = "svg".equals(format) ? 2 : ("png".equals(format) ? 1 : 0);
        String verification = signature.optString("verification").toLowerCase(Locale.ROOT);
        int verificationScore = "artist_verified".equals(verification) ? 3 :
                ("verified".equals(verification) ? 2 : ("unverified".equals(verification) ? 1 : 0));
        int panoramic = signatureAspect(signature) >= 1.4f ? 1 : 0;
        return licenseScore * 1000 + formatScore * 100 + verificationScore * 10 + panoramic;
    }

    private static long signatureArea(JSONObject signature) {
        JSONObject asset = signature.optJSONObject("asset");
        int width = signature.optInt("width");
        int height = signature.optInt("height");
        if (width <= 0 && asset != null) width = asset.optInt("width");
        if (height <= 0 && asset != null) height = asset.optInt("height");
        return width > 0 && height > 0 ? (long) width * height : 0L;
    }

    private static float signatureAspect(JSONObject signature) {
        JSONObject asset = signature.optJSONObject("asset");
        int width = signature.optInt("width");
        int height = signature.optInt("height");
        if (width <= 0 && asset != null) width = asset.optInt("width");
        if (height <= 0 && asset != null) height = asset.optInt("height");
        return width > 0 && height > 0 ? (float) width / (float) height : 2.5f;
    }

    private static String normalizeName(String value) {
        String decomposed = Normalizer.normalize(value.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        StringBuilder normalized = new StringBuilder(decomposed.length());
        for (int i = 0; i < decomposed.length(); i++) {
            char ch = decomposed.charAt(i);
            int type = Character.getType(ch);
            if (type != Character.NON_SPACING_MARK && Character.isLetterOrDigit(ch)) normalized.append(ch);
        }
        return normalized.toString();
    }

    // ---- Networking and drawing ----

    private static String text(String url) throws Exception {
        return new String(bytes(url), StandardCharsets.UTF_8);
    }

    private static byte[] bytes(String url) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(8000);
        connection.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0 Safari/537.36");
        try {
            int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_NOT_FOUND) return "{}".getBytes(StandardCharsets.UTF_8);
            if (status < 200 || status >= 300) {
                throw new java.io.IOException("HTTP " + status + " for " + new URL(url).getHost());
            }
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                for (int count; (count = input.read(buffer)) != -1;) output.write(buffer, 0, count);
                return output.toByteArray();
            }
        } finally {
            connection.disconnect();
        }
    }

    private static void apply(TextView view, String artist, long generation, Art art) {
        if (!isCurrentGeneration(view, generation)) {
            Log.d(TAG, "Discarded stale artwork result for: " + artist);
            return;
        }
        if (!artist.contentEquals(view.getText())) {
            Log.d(TAG, "Discarded artwork because title changed: " + artist);
            return;
        }

        int rootWidth = view.getRootView().getWidth();
        if (rootWidth <= 0) rootWidth = view.getWidth();
        if (rootWidth <= 0) rootWidth = view.getResources().getDisplayMetrics().widthPixels;
        int maxWidth = rootWidth * 2 / 3;
        if (maxWidth <= 0 || art.bitmap.getWidth() <= 0 || art.bitmap.getHeight() <= 0) {
            Log.w(TAG, "Cannot size artwork for artist title: " + artist);
            return;
        }

        float targetHeight = view.getTextSize() * 2f;
        float scale = Math.min(targetHeight / art.bitmap.getHeight(), (float) maxWidth / art.bitmap.getWidth());
        BitmapDrawable drawable = new BitmapDrawable(view.getResources(), art.bitmap);
        drawable.setBounds(0, 0, Math.max(1, Math.round(art.bitmap.getWidth() * scale)),
                Math.max(1, Math.round(art.bitmap.getHeight() * scale)));
        if (art.tint) drawable.setTint(view.getCurrentTextColor());

        SpannableString span = new SpannableString(artist);
        span.setSpan(new ImageSpan(drawable), 0, span.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(span);
        Log.d(TAG, "Applied " + (art.tint ? "signature" : "Apple logo") + " to artist title: " + artist);
    }
}
