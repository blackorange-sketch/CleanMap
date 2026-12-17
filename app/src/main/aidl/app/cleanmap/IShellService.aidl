package app.cleanmap;

interface IShellService {
    void destroy() = 16777114;
    // "package|totalBytes|cacheBytes" for every folder in Android/data and Android/obb
    List<String> scanAndroidDirs() = 1;
    // "d|size|modified|name" for direct children of a folder
    List<String> list(String path) = 2;
    boolean move(String from, String to) = 3;
    boolean delete(String path) = 4;
    boolean clearExternalCache(String pkg) = 5;
    boolean clearData(String pkg) = 6;
    boolean trimCaches() = 7;
}
