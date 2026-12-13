package android.content;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import java.io.File;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class Context {
    private static final Map<String, SharedPreferences> PREFS = new ConcurrentHashMap<>();
    private final ApplicationInfo applicationInfo = new ApplicationInfo();
    private final Resources resources = new Resources();
    private final PackageManager packageManager = new PackageManager();

    public Context getApplicationContext() {
        return this;
    }

    public ApplicationInfo getApplicationInfo() {
        if (applicationInfo.dataDir == null || applicationInfo.dataDir.isEmpty()) {
            applicationInfo.dataDir = getFilesDir().getAbsolutePath();
        }
        return applicationInfo;
    }

    public String getPackageName() {
        return "com.github.tvbox.osc";
    }

    public File getCacheDir() {
        return ensureDir(new File(System.getProperty("java.io.tmpdir"), "solisreel/cache"));
    }

    public File getCodeCacheDir() {
        return getCacheDir();
    }

    public File getFilesDir() {
        return ensureDir(new File(System.getProperty("java.io.tmpdir"), "solisreel/files"));
    }

    public File getExternalFilesDir(String type) {
        return ensureDir(new File(getFilesDir(), type == null ? "ext" : type));
    }

    public SharedPreferences getSharedPreferences(String name, int mode) {
        String raw = (name == null || name.trim().isEmpty()) ? "default" : name.trim();
        String safeName = raw.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (safeName.isEmpty() || ".".equals(safeName) || "..".equals(safeName)) {
            safeName = "default";
        }
        String finalName = safeName;
        return PREFS.computeIfAbsent(finalName, k -> new SharedPreferences.DiskBacked(
                new File(ensureDir(new File(getFilesDir(), "shared_prefs")), finalName + ".json")
        ));
    }

    public File getDatabasePath(String name) {
        File dbDir = ensureDir(new File(getFilesDir(), "databases"));
        String dbName = (name == null || name.trim().isEmpty()) ? "default.db" : name.trim();
        dbName = dbName.replace('\\', '/');
        int slash = dbName.lastIndexOf('/');
        if (slash >= 0) {
            dbName = dbName.substring(slash + 1);
        }
        if (dbName.isEmpty()) {
            dbName = "default.db";
        }
        return new File(dbDir, dbName);
    }

    public String[] databaseList() {
        File dbDir = ensureDir(new File(getFilesDir(), "databases"));
        String[] list = dbDir.list();
        return list != null ? list : new String[0];
    }

    public boolean deleteDatabase(String name) {
        File f = getDatabasePath(name);
        return f.exists() && f.delete();
    }

    public ClassLoader getClassLoader() {
        return Context.class.getClassLoader();
    }

    public Object getSystemService(String name) {
        if ("wifi".equals(name)) {
            return new android.net.wifi.WifiManager();
        }
        if ("connectivity".equals(name)) {
            return new android.net.ConnectivityManager();
        }
        if ("clipboard".equals(name)) {
            return new ClipboardManager();
        }
        return null;
    }

    public int checkSelfPermission(String permission) {
        return 0;
    }

    public int checkCallingOrSelfPermission(String permission) {
        return 0;
    }

    public void startActivity(Intent intent) {
    }

    public Resources getResources() {
        return resources;
    }

    public PackageManager getPackageManager() {
        return packageManager;
    }

    public ContentResolver getContentResolver() {
        return new ContentResolver();
    }

    private static File ensureDir(File dir) {
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }
}
