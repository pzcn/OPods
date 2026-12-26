package dev.pedroz.opods;

// One call only. The app may cancel while the service waits for A2DP.
interface IAudioLease {
    boolean valid(boolean submitting);
}
