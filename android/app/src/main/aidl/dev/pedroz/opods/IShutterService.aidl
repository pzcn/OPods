package dev.pedroz.opods;

import android.os.Bundle;
import dev.pedroz.opods.IAudioLease;

interface IShutterService {
    boolean pressCameraKey() = 0;
    @nullable String foregroundPackage() = 1;
    @nullable Bundle audioCodec(String address, in @nullable Bundle request, long deadline, IAudioLease lease) = 2;
    int syncBattery(String address, in int[] levels, in Bundle details, long deadline, IAudioLease lease) = 4;
    // An exact, verified OPods panel URI registers the service. Null removes only our registration.
    int syncNativeControls(String address, @nullable String panelUri, long deadline, IAudioLease lease) = 5;
    // Shizuku's user-service shutdown transaction.
    oneway void destroy() = 16777114;
}
