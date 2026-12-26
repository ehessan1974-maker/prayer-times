package com.ehessan.prayertimes;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.IOException;
import java.io.FileNotFoundException;

/**
 * مزوّد ملفات مؤقتة — يخدم الملفات من filesDir/shared/ عبر content://com.ehessan.prayertimes.files/<اسم>
 * بلا تبعيات خارجية (بديل androidx FileProvider بنفس سلوك v26.52).
 */
public class TempFileProvider extends ContentProvider {

    @Override public boolean onCreate() { return true; }

    private File fileFor(Uri uri) {
        String name = uri.getLastPathSegment();
        if (name == null || name.length() == 0) return null;
        name = name.replace("/", "_").replace("..", "_");
        return new File(getContext().getFilesDir(), "shared/" + name);
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = fileFor(uri);
        if (f == null || !f.exists()) throw new FileNotFoundException("الملف غير موجود");
        try {
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (FileNotFoundException e) {
            throw e;
        } catch (IOException e) {
            FileNotFoundException wrapped = new FileNotFoundException(
                    e.getMessage() == null ? "تعذر فتح الملف" : e.getMessage());
            wrapped.initCause(e);
            throw wrapped;
        }
    }

    @Override public String getType(Uri uri) {
        String name = uri.getLastPathSegment() == null ? "" : uri.getLastPathSegment();
        String n = name.toLowerCase();
        if (n.endsWith(".mp3") || n.endsWith(".m4a") || n.endsWith(".aac")) return "audio/mpeg";
        if (n.endsWith(".ogg")) return "audio/ogg";
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".txt") || n.endsWith(".json")) return "text/plain";
        return "application/octet-stream";
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
            String[] selectionArgs, String sortOrder) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
