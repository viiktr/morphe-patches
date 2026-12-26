package app.morphe.extension.music.patches;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.google.protobuf.MessageLite;

import app.morphe.extension.music.shared.CommandResolvers;
import app.morphe.extension.music.shared.CommandResolvers.CommandResolver;
import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.innertube.Menu.MenuNavigationItemRenderer;

@SuppressWarnings("unused")
public final class PlayerTitleAlbumPatch {
    private static final String TITLE_CONTAINER_TAG = "morphe_player_title_album_container";

    private static volatile byte[] albumCommand;
    private static volatile String albumTitle;
    private static View hookedTitle;
    private static View hookedRoot;

    private PlayerTitleAlbumPatch() {
    }

    /**
     * Called while the native player menu rows are bound. The app's icon enum identifies
     * the real Go to album row; MenuItems.parse preserves the original endpoint bytes.
     */
    public static void captureAlbumCommand(Object item, Enum<?> icon) {
        try {
            if (icon == null || !"ALBUM".equals(icon.name()) || !(item instanceof MessageLite)) {
                return;
            }

            MenuNavigationItemRenderer renderer = MenuItems.parse(item);
            if (!renderer.hasNavigationEndpoint()) return;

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

            // MenuCommand retains the endpoint's unknown protobuf fields. Serializing it
            // therefore forwards the native navigation command rather than rebuilding it.
            albumCommand = renderer.getNavigationEndpoint().toByteArray();
            albumTitle = text.toString();
            install(root);
        } catch (Exception ex) {
            Logger.printException(() -> "captureAlbumCommand failure", ex);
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
        byte[] command = albumCommand;
        String expectedTitle = albumTitle;
        CharSequence currentTitle = ((TextView) view).getText();

        // A command captured for a previous track must never be replayed after the title changes.
        if (command == null || expectedTitle == null || currentTitle == null
                || !expectedTitle.contentEquals(currentTitle)) {
            return;
        }

        Utils.runOnMainThreadNowOrLater(() -> {
            for (CommandResolver resolver : CommandResolvers.getCommandResolvers()) {
                try {
                    resolver.patch_resolveCommand(command);
                } catch (Exception ex) {
                    Logger.printException(() -> "openAlbum failure", ex);
                }
            }
        });
    }
}
