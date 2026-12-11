package com.limelight;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.UriMatcher;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import com.limelight.utils.CacheHelper;
import com.limelight.utils.TvProgramArt;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;

/**
 * Serves the launcher, read-only, the cached box art of games (Android's app shortcuts) and the 16:9 cards of the TV home
 * screen row ({@link TvProgramArt}).
 */
public class PosterContentProvider extends ContentProvider {


    public static final String AUTHORITY = "poster." + BuildConfig.APPLICATION_ID;
    public static final String PNG_MIME_TYPE = "image/png";
    public static final String JPEG_MIME_TYPE = "image/jpeg";
    public static final int APP_ID_PATH_INDEX = 2;
    public static final int COMPUTER_UUID_PATH_INDEX = 1;

    private static final UriMatcher sUriMatcher;
    private static final String BOXART_PATH = "boxart";
    private static final String TV_CARD_PATH = "tvcard";
    private static final String VERSION_QUERY = "v";
    private static final int BOXART_URI_ID = 1;
    private static final int TV_CARD_URI_ID = 2;

    static {
        sUriMatcher = new UriMatcher(UriMatcher.NO_MATCH);
        sUriMatcher.addURI(AUTHORITY, BOXART_PATH + "/*/*", BOXART_URI_ID);
        sUriMatcher.addURI(AUTHORITY, TV_CARD_PATH + "/*/*", TV_CARD_URI_ID);
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new UnsupportedOperationException("This provider is only for read mode");
        }

        int match = sUriMatcher.match(uri);
        if (match != BOXART_URI_ID && match != TV_CARD_URI_ID) {
            throw new FileNotFoundException();
        }
        List<String> segments = uri.getPathSegments();
        String uuid = segments.get(COMPUTER_UUID_PATH_INDEX);
        String appId = segments.get(APP_ID_PATH_INDEX);
        File file = match == BOXART_URI_ID
                ? resolveBoxArtFile(getContext().getCacheDir(), uuid, appId)
                : resolveTvCardFile(getContext().getFilesDir(), uuid, appId);
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    /**
     * Maps untrusted URI segments to an existing cached box art file. The provider is exported,
     * so the result is guaranteed to be a regular file inside {@code <cacheDir>/boxart}.
     *
     * @throws FileNotFoundException if the ids are malformed, escape the cache or the file is missing
     */
    static File resolveBoxArtFile(File cacheDir, String uuid, String appId) throws FileNotFoundException {
        int id = checkIds(uuid, appId);
        try {
            return inside(new File(cacheDir, BOXART_PATH),
                    CacheHelper.openPath(false, cacheDir, BOXART_PATH, uuid, id + ".png"));
        } catch (IllegalArgumentException e) {
            throw new FileNotFoundException();
        }
    }

    /**
     * Maps untrusted URI segments to an existing TV card, a regular file inside {@code <filesDir>/tvchannel}.
     *
     * @throws FileNotFoundException if the ids are malformed, escape the folder or the card is missing
     */
    static File resolveTvCardFile(File filesDir, String uuid, String appId) throws FileNotFoundException {
        int id = checkIds(uuid, appId);
        try {
            return inside(new File(filesDir, TvProgramArt.DIR), TvProgramArt.file(filesDir, uuid, id));
        } catch (IllegalArgumentException e) {
            throw new FileNotFoundException();
        }
    }

    /** The app id of well-formed ids: a PC id that cannot name another folder and a decimal app id. */
    private static int checkIds(String uuid, String appId) throws FileNotFoundException {
        if (uuid == null || uuid.isEmpty() || uuid.equals(".") || uuid.equals("..")
                || uuid.indexOf('/') >= 0 || uuid.indexOf('\\') >= 0
                || uuid.indexOf('%') >= 0 || uuid.indexOf('\0') >= 0) {
            throw new FileNotFoundException();
        }
        if (appId == null || appId.isEmpty() || appId.length() > 10) {
            throw new FileNotFoundException();
        }
        for (int i = 0; i < appId.length(); i++) {
            char c = appId.charAt(i);
            if (c < '0' || c > '9') {
                throw new FileNotFoundException();
            }
        }
        try {
            return Integer.parseInt(appId);
        } catch (NumberFormatException e) {
            throw new FileNotFoundException();
        }
    }

    /** [file] when it is an existing regular file below [root], resolved canonically. */
    private static File inside(File root, File file) throws FileNotFoundException {
        try {
            File canonicalRoot = root.getCanonicalFile();
            File canonical = file.getCanonicalFile();
            if (canonical.getPath().startsWith(canonicalRoot.getPath() + File.separator) && canonical.isFile()) {
                return canonical;
            }
        } catch (IOException e) {
            // fall through
        }
        throw new FileNotFoundException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("This provider is only for read mode");
    }

    @Override
    public String getType(Uri uri) {
        return sUriMatcher.match(uri) == TV_CARD_URI_ID ? JPEG_MIME_TYPE : PNG_MIME_TYPE;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("This provider is only for read mode");
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        throw new UnsupportedOperationException("This provider doesn't support query");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection,
                      String[] selectionArgs) {
        throw new UnsupportedOperationException("This provider is support read only");
    }


    public static Uri createBoxArtUri(String uuid, String appId) {
        return new Uri.Builder()
                .scheme(ContentResolver.SCHEME_CONTENT)
                .authority(AUTHORITY)
                .appendPath(BOXART_PATH)
                .appendPath(uuid)
                .appendPath(appId)
                .build();
    }

    /**
     * The TV card of a game; [version] changes with each new card (the launcher caches images by their address), the
     * provider ignores it.
     */
    public static Uri createTvCardUri(String uuid, int appId, long version) {
        return new Uri.Builder()
                .scheme(ContentResolver.SCHEME_CONTENT)
                .authority(AUTHORITY)
                .appendPath(TV_CARD_PATH)
                .appendPath(uuid)
                .appendPath(Integer.toString(appId))
                .appendQueryParameter(VERSION_QUERY, Long.toString(version))
                .build();
    }
}
