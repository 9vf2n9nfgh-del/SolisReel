package android.database.sqlite;

import android.content.ContentValues;
import android.database.Cursor;

public class SQLiteDatabase extends SQLiteClosable {
    public static final int OPEN_READWRITE = 0;
    public static final int OPEN_READONLY = 1;
    public static final int CREATE_IF_NECESSARY = 0x10000000;
    public static final int CONFLICT_REPLACE = 5;

    public interface CursorFactory {}

    private static final Cursor EMPTY_CURSOR = new Cursor() {
        private boolean closed = false;
        @Override public int getCount() { return 0; }
        @Override public int getPosition() { return -1; }
        @Override public boolean move(int offset) { return false; }
        @Override public boolean moveToPosition(int position) { return false; }
        @Override public boolean moveToFirst() { return false; }
        @Override public boolean moveToLast() { return false; }
        @Override public boolean moveToNext() { return false; }
        @Override public boolean moveToPrevious() { return false; }
        @Override public boolean isFirst() { return false; }
        @Override public boolean isLast() { return false; }
        @Override public boolean isBeforeFirst() { return true; }
        @Override public boolean isAfterLast() { return true; }
        @Override public int getColumnIndex(String columnName) { return -1; }
        @Override public int getColumnIndexOrThrow(String columnName) { throw new IllegalArgumentException(columnName); }
        @Override public String getColumnName(int columnIndex) { return ""; }
        @Override public String[] getColumnNames() { return new String[0]; }
        @Override public int getColumnCount() { return 0; }
        @Override public byte[] getBlob(int columnIndex) { return new byte[0]; }
        @Override public String getString(int columnIndex) { return ""; }
        @Override public short getShort(int columnIndex) { return 0; }
        @Override public int getInt(int columnIndex) { return 0; }
        @Override public long getLong(int columnIndex) { return 0L; }
        @Override public float getFloat(int columnIndex) { return 0f; }
        @Override public double getDouble(int columnIndex) { return 0d; }
        @Override public int getType(int columnIndex) { return 0; }
        @Override public boolean isNull(int columnIndex) { return true; }
        @Override public void close() { closed = true; }
        @Override public boolean isClosed() { return closed; }
    };

    private boolean open = true;
    private String path = ":memory:";

    public SQLiteDatabase() {}

    public SQLiteDatabase(String path) {
        this.path = path;
    }

    public static SQLiteDatabase openOrCreateDatabase(String path, Object factory) {
        return new SQLiteDatabase(path);
    }

    public static SQLiteDatabase openOrCreateDatabase(String path, CursorFactory factory) {
        return new SQLiteDatabase(path);
    }

    public static SQLiteDatabase openDatabase(String path, Object factory, int flags) {
        return new SQLiteDatabase(path);
    }

    public static SQLiteDatabase openDatabase(String path, CursorFactory factory, int flags) {
        return new SQLiteDatabase(path);
    }

    public void execSQL(String sql) {}
    public void execSQL(String sql, Object[] bindArgs) {}
    public long insert(String table, String nullColumnHack, ContentValues values) { return -1L; }
    public long insertWithOnConflict(String table, String nullColumnHack, ContentValues initialValues, int conflictAlgorithm) { return -1L; }
    public long replace(String table, String nullColumnHack, ContentValues initialValues) { return -1L; }
    public int update(String table, ContentValues values, String whereClause, String[] whereArgs) { return 0; }
    public int delete(String table, String whereClause, String[] whereArgs) { return 0; }
    public Cursor rawQuery(String sql, String[] selectionArgs) { return EMPTY_CURSOR; }
    public Cursor query(String table, String[] columns, String selection, String[] selectionArgs, String groupBy, String having, String orderBy) { return EMPTY_CURSOR; }
    public Cursor query(String table, String[] columns, String selection, String[] selectionArgs, String groupBy, String having, String orderBy, String limit) { return EMPTY_CURSOR; }
    public void beginTransaction() {}
    public void setTransactionSuccessful() {}
    public void endTransaction() {}
    public boolean isOpen() { return open; }
    public String getPath() { return path; }

    @Override
    protected void onAllReferencesReleased() {
        open = false;
    }
}
