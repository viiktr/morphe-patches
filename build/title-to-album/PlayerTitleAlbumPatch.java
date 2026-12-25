package app.morphe.extension.music.patches;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Scanner;

import app.morphe.extension.music.shared.VideoInformation;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;

@SuppressWarnings("unused")
public final class PlayerTitleAlbumPatch {
    private static View hookedRoot;\n    private static volatile String currentVideoId;
    private static volatile boolean loading;

    /** Injection point. Called when the track changes. */
    public static void onVideoId(String videoId) {
        currentVideoId = videoId;
        Utils.runOnMainThread(PlayerTitleAlbumPatch::install);
    }

    private static void install() {
        try {
            Activity activity = Utils.getActivity();
            if (activity == null) return;
            View root = activity.getWindow().getDecorView();
            if (root != hookedRoot) {
                hookedRoot = root;
                root.getViewTreeObserver().addOnGlobalLayoutListener(() -> attach(root));
            }
            attach(root);
        } catch (Exception ex) {
            Logger.printException(() -> "install failure", ex);
        }
    }

    private static void attach(View root) {
        View song = findById(root, "current_song_view");
        if (song != null) hook(findById(song, "title"));
        hook(findById(root, "player_title"));
    }

    private static View findById(View parent, String name) {
        int id = parent.getResources().getIdentifier(name, "id", parent.getContext().getPackageName());
        return id == 0 ? null : parent.findViewById(id);
    }

    private static void hook(View title) {
        if (title == null || title.hasOnClickListeners()) return;
        title.setOnClickListener(PlayerTitleAlbumPatch::openAlbum);
    }

    private static void openAlbum(View view) {
        String videoId = currentVideoId;
        if (videoId == null || videoId.isEmpty()) {
            Utils.showToastShort("No release page for this track");
            return;
        }
        if (loading) return;
        loading = true;
        Utils.runOnBackgroundThread(() -> {
            try {
                String albumId = parseAlbumId(requestNext(videoId), videoId);
                Utils.runOnMainThread(() -> {
                    if (!videoId.equals(currentVideoId)) return;
                    if (albumId == null) {
                        Utils.showToastShort("No release page for this track");
                        return;
                    }
                    Context context = view.getContext();
                    context.startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://music.youtube.com/browse/" + albumId))
                            .setPackage(context.getPackageName()));
                });
            } catch (Exception ex) {
                Logger.printInfo(() -> "album lookup failure", ex);
                Utils.showToastShort("Could not load release page");
            } finally {
                loading = false;
            }
        });
    }

    private static JSONObject requestNext(String videoId) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(
                "https://music.youtube.com/youtubei/v1/next?prettyPrint=false").openConnection();
        try {
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            JSONObject client = new JSONObject()
                    .put("clientName", "WEB_REMIX")
                    .put("clientVersion", "1.20261201.01.00");
            JSONObject body = new JSONObject()
                    .put("context", new JSONObject().put("client", client))
                    .put("videoId", videoId);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            try (InputStream in = connection.getInputStream();
                 Scanner scanner = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
                return new JSONObject(scanner.next());
            }
        } finally {
            connection.disconnect();
        }
    }

    static String parseAlbumId(Object node, String videoId) {
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            JSONObject row = object.optJSONObject("playlistPanelVideoRenderer");
            if (row != null && videoId.equals(row.optString("videoId"))) return findAlbumId(row);
            for (Iterator<String> keys = object.keys(); keys.hasNext();) {
                String found = parseAlbumId(object.opt(keys.next()), videoId);
                if (found != null) return found;
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                String found = parseAlbumId(array.opt(i), videoId);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String findAlbumId(Object node) {
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            String id = object.optString("browseId");
            if (id.startsWith("MPREb_")) return id;
            for (Iterator<String> keys = object.keys(); keys.hasNext();) {
                String found = findAlbumId(object.opt(keys.next()));
                if (found != null) return found;
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                String found = findAlbumId(array.opt(i));
                if (found != null) return found;
            }
        }
        return null;
    }
}
