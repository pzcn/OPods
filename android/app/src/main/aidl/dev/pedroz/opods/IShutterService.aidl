package dev.pedroz.opods;

interface IShutterService {
    boolean pressCameraKey() = 0;
    @nullable String foregroundPackage() = 1;
    // Shizuku's user-service shutdown transaction.
    oneway void destroy() = 16777114;
}
