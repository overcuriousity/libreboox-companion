package dev.overcuriousity.libreboox.companion;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * How many notebooks and folders the notes app holds outside its trash, read from its exported
 * provider. Only the type and status columns are read: never a title or content, and only the
 * numbers go to libreboox (POST notes).
 */
final class NoteCount {
    static final String NOTES = "content://com.onyx.android.sdk.note.ContentProvider/NoteModel";
    /** The notes app's NoteModel: type 1 a notebook, 0 a folder; status 1 live, 0 in its trash. */
    static final int NOTEBOOK = 1, FOLDER = 0, LIVE = 1;

    final int notebooks, folders;

    NoteCount(int notebooks, int folders) { this.notebooks = notebooks; this.folders = folders; }

    /** Each row is {type, status}; null where the column is missing or empty (no status: live). */
    static NoteCount count(Iterable<Integer[]> rows) {
        int notebooks = 0, folders = 0;
        for (Integer[] row : rows) {
            Integer type = row.length > 0 ? row[0] : null, status = row.length > 1 ? row[1] : null;
            if (type == null || (status != null && status != LIVE)) continue;
            if (type == NOTEBOOK) notebooks++;
            else if (type == FOLDER) folders++;
        }
        return new NoteCount(notebooks, folders);
    }

    /** The body of POST notes; null counts when the notes app could not be read. */
    static JSONObject body(NoteCount count, long now) throws JSONException {
        return new JSONObject()
            .put("notebooks", count == null ? JSONObject.NULL : count.notebooks)
            .put("folders", count == null ? JSONObject.NULL : count.folders)
            .put("measuredAt", now);
    }

    /** The count, or null when the notes app is missing or refuses. A firmware without the status column is retried without it. */
    static NoteCount read(ContentResolver resolver) {
        Uri notes = Uri.parse(NOTES);
        for (String[] projection : new String[][] {{"type", "status"}, {"type"}}) {
            try (Cursor c = resolver.query(notes, projection, null, null, null)) {
                if (c == null) return null;
                int type = c.getColumnIndex("type"), status = c.getColumnIndex("status");
                List<Integer[]> rows = new ArrayList<>();
                while (c.moveToNext()) rows.add(new Integer[] {value(c, type), value(c, status)});
                return count(rows);
            } catch (RuntimeException e) {
                // The provider refused this projection: try the next one.
            }
        }
        return null;
    }

    private static Integer value(Cursor c, int column) { return column < 0 || c.isNull(column) ? null : c.getInt(column); }

    @Override public String toString() { return notebooks + "/" + folders; }
}
