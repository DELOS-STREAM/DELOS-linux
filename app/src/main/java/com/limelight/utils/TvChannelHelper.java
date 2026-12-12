package com.limelight.utils;

import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteException;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.media.tv.TvContract;
import android.net.Uri;

import androidx.core.content.res.ResourcesCompat;

import com.limelight.LimeLog;
import com.limelight.PosterContentProvider;
import com.limelight.R;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The Android TV home screen row of recently played games: one preview channel per PC, named after it, with a program per
 * game started on it (newest first, at most {@link TvRecentGames#MAX_PROGRAMS}), each with its 16:9 card
 * ({@link TvProgramArt}) and the signed shortcut intent that starts it through {@link com.limelight.ShortcutTrampoline}.
 * Games the PC no longer lists and PCs removed from Delos leave the row. Only on devices with the Leanback feature; all
 * work runs in order on one background thread.
 */
public class TvChannelHelper {

    // TvContractCompat.PreviewPrograms.ASPECT_RATIO_MOVIE_POSTER; the framework class has no constant for it
    private static final int ASPECT_RATIO_MOVIE_POSTER = 5;
    private static final int TYPE_GAME = 12;
    private static final int ID_INDEX = 0;
    private static final int INTERNAL_PROVIDER_ID_INDEX = 1;
    private static final int PROGRAM_WEIGHT_INDEX = 2;
    // Package-private: the tests wait for it
    static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> new Thread(r, "TvChannel"));

    private final Context context;

    public TvChannelHelper(Context context) {
        this.context = context.getApplicationContext();
    }

    /** A game of [computer] was started: its PC's channel and its program are made or brought up to date. */
    void reportGameLaunched(ComputerDetails computer, NvApp app) {
        if (!isAndroidTV() || !HostIds.isValidUuid(computer.uuid)) {
            return;
        }
        run(() -> {
            Long channelId = createTvChannel(computer);
            if (channelId != null) {
                addGameToChannel(channelId, computer, app);
            }
        });
    }

    /** The PC [uuid] confirmed its game list [apps]: the programs of games no longer in it leave its channel. */
    public void appsChanged(String uuid, List<NvApp> apps) {
        if (!isAndroidTV() || !HostIds.isValidUuid(uuid)) {
            return;
        }
        Set<String> ids = new HashSet<>();
        for (NvApp app : apps) {
            ids.add(Integer.toString(app.getAppId()));
        }
        run(() -> {
            Long channelId = getChannelId(uuid);
            if (channelId != null) {
                deletePrograms(uuid, TvRecentGames.stale(queryPrograms(channelId), ids));
            }
        });
    }

    /** The PC [uuid] was removed from Delos: its channel (with its programs) and its cards go. */
    public void computerRemoved(String uuid) {
        if (!isAndroidTV() || !HostIds.isValidUuid(uuid)) {
            return;
        }
        run(() -> {
            Long channelId = getChannelId(uuid);
            if (channelId != null) {
                context.getContentResolver().delete(TvContract.buildChannelUri(channelId), null, null);
            }
            kotlin.io.FilesKt.deleteRecursively(TvProgramArt.pcDir(context.getFilesDir(), uuid));
        });
    }

    /**
     * Runs [task] on the row's thread. The TV provider is a vendor component: one that refuses a call (HarmonyOS devices
     * report Leanback without implementing these URIs) leaves the row as it is instead of ending the app.
     */
    private static void run(Runnable task) {
        WORKER.execute(() -> {
            try {
                task.run();
            } catch (IllegalArgumentException | SecurityException | SQLiteException e) {
                LimeLog.warning("TV channel update failed: " + e);
            }
        });
    }

    /** The PC's channel id, made now if it has none. */
    private Long createTvChannel(ComputerDetails computer) {
        ChannelBuilder builder = new ChannelBuilder()
                .setType(TvContract.Channels.TYPE_PREVIEW)
                .setDisplayName(computer.name)
                .setInternalProviderId(computer.uuid)
                .setAppLinkIntent(ServerHelper.createPcShortcutIntent(context, computer));

        Long channelId = getChannelId(computer.uuid);
        if (channelId != null) {
            context.getContentResolver().update(TvContract.buildChannelUri(channelId),
                    builder.toContentValues(), null, null);
            return channelId;
        }

        Uri channelUri = context.getContentResolver().insert(
                TvContract.Channels.CONTENT_URI, builder.toContentValues());
        if (channelUri == null) {
            return null;
        }
        long id = ContentUris.parseId(channelUri);
        updateChannelIcon(id);
        return id;
    }

    private void updateChannelIcon(long channelId) {
        Bitmap logo = drawableToBitmap(ResourcesCompat.getDrawable(context.getResources(), R.drawable.ic_channel, null));
        try {
            Uri localUri = TvContract.buildChannelLogoUri(channelId);
            try (OutputStream outputStream = context.getContentResolver().openOutputStream(localUri)) {
                logo.compress(Bitmap.CompressFormat.PNG, 100, outputStream);
                outputStream.flush();
            } catch (SQLiteException | IOException e) {
                LimeLog.warning("Failed to store the logo to the system content provider.");
                e.printStackTrace();
            }
        } finally {
            logo.recycle();
        }
    }

    private Bitmap drawableToBitmap(Drawable drawable) {
        int width = context.getResources().getDimensionPixelSize(R.dimen.tv_channel_logo_width);
        int height = context.getResources().getDimensionPixelSize(R.dimen.tv_channel_logo_width);

        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
        drawable.draw(canvas);
        return bitmap;
    }

    private void addGameToChannel(long channelId, ComputerDetails computer, NvApp app) {
        long now = System.currentTimeMillis();
        String appId = Integer.toString(app.getAppId());
        PreviewProgramBuilder builder = new PreviewProgramBuilder()
                .setChannelId(channelId)
                .setType(TYPE_GAME)
                .setTitle(app.getAppName())
                .setIntent(ServerHelper.createAppShortcutIntent(context, computer, app))
                .setInternalProviderId(appId)
                // The newest start weighs most, so the launcher shows it first
                .setWeight(TvRecentGames.weight(now));
        try {
            TvProgramArt.render(context, computer.uuid, app);
            builder.setPosterArtAspectRatio(TvContract.PreviewPrograms.ASPECT_RATIO_16_9)
                    .setPosterArtUri(PosterContentProvider.createTvCardUri(computer.uuid, app.getAppId(), now));
        } catch (IOException e) {
            LimeLog.warning("TV card not stored, the program shows the box art: " + e.getMessage());
            builder.setPosterArtAspectRatio(ASPECT_RATIO_MOVIE_POSTER)
                    .setPosterArtUri(PosterContentProvider.createBoxArtUri(computer.uuid, appId));
        }

        // The game's earlier program goes and a new one follows: the newest start is both the heaviest and the latest row,
        // so it leads on launchers that order by weight and on those that keep the order programs were added in. A program
        // the user removed from the row comes back the same way.
        for (TvRecentGames.Program program : queryPrograms(channelId)) {
            if (appId.equals(program.getAppId())) {
                context.getContentResolver().delete(TvContract.buildPreviewProgramUri(program.getId()), null, null);
            }
        }
        context.getContentResolver().insert(TvContract.PreviewPrograms.CONTENT_URI, builder.toContentValues());
        TvContract.requestChannelBrowsable(context, channelId);
        deletePrograms(computer.uuid, TvRecentGames.stale(queryPrograms(channelId), null));
    }

    private Long getChannelId(String computerUuid) {
        try (Cursor cursor = context.getContentResolver().query(
                TvContract.Channels.CONTENT_URI,
                new String[] {TvContract.Channels._ID, TvContract.Channels.COLUMN_INTERNAL_PROVIDER_ID},
                null,
                null,
                null)) {
            if (cursor == null) {
                return null;
            }
            while (cursor.moveToNext()) {
                if (computerUuid.equals(cursor.getString(INTERNAL_PROVIDER_ID_INDEX))) {
                    return cursor.getLong(ID_INDEX);
                }
            }
            return null;
        }
    }

    private List<TvRecentGames.Program> queryPrograms(long channelId) {
        List<TvRecentGames.Program> programs = new ArrayList<>();
        try (Cursor cursor = queryProgramCursor(channelId)) {
            while (cursor != null && cursor.moveToNext()) {
                programs.add(new TvRecentGames.Program(cursor.getLong(ID_INDEX),
                        cursor.getString(INTERNAL_PROVIDER_ID_INDEX), cursor.getInt(PROGRAM_WEIGHT_INDEX)));
            }
        }
        return programs;
    }

    private Cursor queryProgramCursor(long channelId) {
        return context.getContentResolver().query(
                TvContract.buildPreviewProgramsUriForChannel(channelId),
                new String[] {TvContract.PreviewPrograms._ID, TvContract.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID,
                        TvContract.PreviewPrograms.COLUMN_WEIGHT},
                null,
                null,
                null);
    }

    /** Deletes [programs] of the PC [uuid] and their cards. */
    private void deletePrograms(String uuid, List<TvRecentGames.Program> programs) {
        for (TvRecentGames.Program program : programs) {
            context.getContentResolver().delete(TvContract.buildPreviewProgramUri(program.getId()), null, null);
            int appId;
            try {
                appId = Integer.parseInt(program.getAppId());
            } catch (NumberFormatException e) {
                continue;
            }
            File card = TvProgramArt.file(context.getFilesDir(), uuid, appId);
            kotlin.io.FilesKt.deleteRecursively(card.getParentFile());
        }
    }

    private static String toUriString(Intent intent) {
        return intent == null ? null : intent.toUri(Intent.URI_INTENT_SCHEME);
    }

    private boolean isAndroidTV() {
        return context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK);
    }

    private static class PreviewProgramBuilder {

        private final ContentValues mValues = new ContentValues();

        public PreviewProgramBuilder setChannelId(long channelId) {
            mValues.put(TvContract.PreviewPrograms.COLUMN_CHANNEL_ID, channelId);
            return this;
        }

        public PreviewProgramBuilder setType(int type) {
            mValues.put(TvContract.PreviewPrograms.COLUMN_TYPE, type);
            return this;
        }

        public PreviewProgramBuilder setTitle(String title) {
            mValues.put(TvContract.PreviewPrograms.COLUMN_TITLE, title);
            return this;
        }

        public PreviewProgramBuilder setPosterArtAspectRatio(int aspectRatio) {
            mValues.put(TvContract.PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, aspectRatio);
            return this;
        }

        public PreviewProgramBuilder setIntent(Intent intent) {
            mValues.put(TvContract.PreviewPrograms.COLUMN_INTENT_URI, toUriString(intent));
            return this;
        }

        public PreviewProgramBuilder setInternalProviderId(String id) {
            mValues.put(TvContract.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID, id);
            return this;
        }

        public PreviewProgramBuilder setPosterArtUri(Uri uri) {
            mValues.put(TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI, uri.toString());
            return this;
        }

        public PreviewProgramBuilder setWeight(int weight) {
            mValues.put(TvContract.PreviewPrograms.COLUMN_WEIGHT, weight);
            return this;
        }

        public ContentValues toContentValues() {
            return new ContentValues(mValues);
        }

    }

    private static class ChannelBuilder {

        private final ContentValues mValues = new ContentValues();

        public ChannelBuilder setType(String type) {
            mValues.put(TvContract.Channels.COLUMN_TYPE, type);
            return this;
        }

        public ChannelBuilder setDisplayName(String displayName) {
            mValues.put(TvContract.Channels.COLUMN_DISPLAY_NAME, displayName);
            return this;
        }

        public ChannelBuilder setInternalProviderId(String internalProviderId) {
            mValues.put(TvContract.Channels.COLUMN_INTERNAL_PROVIDER_ID, internalProviderId);
            return this;
        }

        public ChannelBuilder setAppLinkIntent(Intent intent) {
            mValues.put(TvContract.Channels.COLUMN_APP_LINK_INTENT_URI, toUriString(intent));
            return this;
        }

        public ContentValues toContentValues() {
            return new ContentValues(mValues);
        }

    }
}
