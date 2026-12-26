package app.morphe.extension.music.patches;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.google.protobuf.MessageLite;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.innertube.Menu.MenuNavigationItemRenderer;

@SuppressWarnings("unused")
public final class PlayerTitleAlbumPatch {
    private static final String TITLE_CONTAINER_TAG = "morphe_player_title_album_container";

    /**
     * Implemented directly by YouTube Music's command resolver class during patching.
     * Object is used for the obfuscated app-specific protobuf command type.
     */
    public interface NativeCommandResolver {
        void patch_resolveNativeCommand(Object command);
    }

    private static final List<WeakReference<NativeCommandResolver>> resolvers =
            new CopyOnWriteArrayList<>();

    private static volatile MessageLite albumCommand;
    private static volatile String albumTitle;
    private static volatile String pendingAlbumTitle;
    private static View hookedTitle;
    private static View hookedRoot;

    private PlayerTitleAlbumPatch() {
    }

    public static void setNativeCommandResolver(NativeCommandResolver resolver) {
        try {
            for (WeakReference<NativeCommandResolver> ref : resolvers) {
                NativeCommandResolver existing = ref.get();
                if (existing == null) {
                    resolvers.remove(ref);
                } else if (existing == resolver) {
                    return;
                }
            }
            resolvers.add(new WeakReference<>(resolver));
        } catch (Exception ex) {
            Logger.printException(() -> "setNativeCommandResolver failure", ex);
        }
    }

    /**
     * Called while native player menu rows are bound. The ALBUM icon identifies the
     * real Go to album row; retain its protobuf command object without serializing/reparsing.
     */
    public static void captureAlbumCommand(Object item, Enum<?> icon) {
        try {
            if (icon == null || !"ALBUM".equals(icon.name()) || !(item instanceof MessageLite)) {
                return;
            }

            MenuNavigationItemRenderer renderer = MenuItems.parse(item);
            if (!renderer.hasNavigationEndpoint()) return;

            MessageLite command = renderer.getNavigationEndpoint();
            Activity activity = Utils.getActivity();
            if (activity == null) return;

            View root = activity.getWindow().getDecorView();
            TextView title = findPlayerTitle(root);
            if (title == null) {
                install(root);
                title = findPlayerTitle(root);
            }
            if (title == null) return;

            CharSequence text = title.getText();
            if (text == null || text.length() == 0) return;

            albumCommand = command;
            albumTitle = text.toString();
            install(root);

            // If the user tapped the title before the menu command was available,
            // the title handler opened the native overflow menu. Resolve as soon as
            // the ALBUM row has been bound, after the menu binder returns.
            String pending = pendingAlbumTitle;
            if (pending != null && pending.equals(albumTitle)) {
                pendingAlbumTitle = null;
                new Handler(Looper.getMainLooper()).post(PlayerTitleAlbumPatch::executeCapturedAlbumCommand);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "captureAlbumCommand failure", ex);
        }
    }

    /** Called from the watch-while layout's onFinishInflate hook. */
    public static void installTitleHook(View root) {
        try {
            if (root != null) install(root);
        } catch (Exception ex) {
            Logger.printException(() -> "installTitleHook failure", ex);
        }
    }

    private static void install(View root) {
        if (root != hookedRoot) {
            hookedRoot = root;
            root.getViewTreeObserver().addOnGlobalLayoutListener(() -> attachTitle(root));
        }
        attachTitle(root);
    }

    private static void attachTitle(View root) {
        TextView title = findPlayerTitle(root);
        if (title == null || title == hookedTitle) return;
        hookedTitle = title;
        title.setOnClickListener(PlayerTitleAlbumPatch::openAlbum);
    }

    private static TextView findPlayerTitle(View root) {
        View container = root.findViewWithTag(TITLE_CONTAINER_TAG);
        return container == null ? null : firstTextView(container);
    }

    private static TextView firstTextView(View view) {
        if (view instanceof TextView) return (TextView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = firstTextView(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void openAlbum(View view) {
        CharSequence currentTitle = ((TextView) view).getText();
        if (currentTitle == null || currentTitle.length() == 0) return;

        MessageLite command = albumCommand;
        String expectedTitle = albumTitle;
        if (command != null && expectedTitle != null && expectedTitle.contentEquals(currentTitle)) {
            executeCapturedAlbumCommand();
            return;
        }

        // No album command has been captured yet. Open the app's own overflow menu
        // programmatically; its ALBUM row binder supplies the original command.
        pendingAlbumTitle = currentTitle.toString();
        View overflow = findOverflowButton(view.getRootView());
        if (overflow == null || !overflow.performClick()) {
            pendingAlbumTitle = null;
            Logger.print(() -> "Player title tapped but native overflow button was not found");
        }
    }

    private static View findOverflowButton(View root) {
        try {
            int castId = root.getContext().getResources().getIdentifier(
                    "cast_button_container", "id", root.getContext().getPackageName());
            if (castId == 0) return null;
            View castButton = root.findViewById(castId);
            if (castButton == null || !(castButton.getParent() instanceof ViewGroup)) return null;

            ViewGroup topBar = (ViewGroup) castButton.getParent();
            int castIndex = topBar.indexOfChild(castButton);
            // The native top bar order is collapse, spacer, audio/video switch, cast, overflow.
            for (int i = topBar.getChildCount() - 1; i > castIndex; i--) {
                View candidate = topBar.getChildAt(i);
                if (candidate.getVisibility() == View.VISIBLE && candidate.isClickable()) {
                    return candidate;
                }
            }
        } catch (Exception ex) {
            Logger.printException(() -> "findOverflowButton failure", ex);
        }
        return null;
    }

    private static void executeCapturedAlbumCommand() {
        MessageLite command = albumCommand;
        if (command == null) return;

        Utils.runOnMainThreadNowOrLater(() -> {
            List<NativeCommandResolver> existing = new ArrayList<>(resolvers.size());
            for (WeakReference<NativeCommandResolver> ref : resolvers) {
                NativeCommandResolver resolver = ref.get();
                if (resolver != null) existing.add(resolver);
            }
            for (NativeCommandResolver resolver : existing) {
                try {
                    resolver.patch_resolveNativeCommand(command);
                } catch (Exception ex) {
                    Logger.printException(() -> "openAlbum failure", ex);
                }
            }
        });
    }
}
