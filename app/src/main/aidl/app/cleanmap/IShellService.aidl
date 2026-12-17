package app.cleanmap;

interface IShellService {
    void destroy() = 16777114;
    // "package|totalBytes|cacheBytes" for every folder in Android/data and Android/obb
    List<String> scanAndroidDirs() = 1;
}
