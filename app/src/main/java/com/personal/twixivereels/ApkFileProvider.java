package com.personal.twixivereels;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Minimal zero-dependency ContentProvider that exposes only the single downloaded
 * update APK file inside the app cache directory to the system package installer.
 */
public class ApkFileProvider extends ContentProvider {

    public static final String AUTHORITY = "com.personal.twixivereels.apkprovider";
    public static final String UPDATE_FILE_NAME = "update.apk";

    public static File getUpdateFile(Context context) {
        File dir = new File(context.getCacheDir(), "updates");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return new File(dir, UPDATE_FILE_NAME);
    }

    public static Uri getUpdateUri() {
        return Uri.parse("content://" + AUTHORITY + "/" + UPDATE_FILE_NAME);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!UPDATE_FILE_NAME.equals(uri.getLastPathSegment())) {
            throw new FileNotFoundException("Invalid path: " + uri);
        }
        Context ctx = getContext();
        if (ctx == null) {
            throw new FileNotFoundException("Context unavailable");
        }
        File file = getUpdateFile(ctx);
        if (!file.exists()) {
            throw new FileNotFoundException("Update APK not found");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        Context ctx = getContext();
        if (ctx == null || !UPDATE_FILE_NAME.equals(uri.getLastPathSegment())) {
            return null;
        }
        File file = getUpdateFile(ctx);
        String[] cols = projection != null ? projection : new String[]{
                OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE
        };
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = UPDATE_FILE_NAME;
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = file.exists() ? file.length() : 0L;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
