package dev.pedroz.opods;

import android.os.Bundle;
import dev.pedroz.opods.IAudioLease;

interface IShutterService {
    boolean pressCameraKey() = 0;
    @nullable String foregroundPackage() = 1;
    @nullable Bundle audioCodec(String address, in @nullable Bundle request, long deadline, IAudioLease lease) = 2;
    // Shizuku's user-service shutdown transaction.
    oneway void destroy() = 16777114;
}
