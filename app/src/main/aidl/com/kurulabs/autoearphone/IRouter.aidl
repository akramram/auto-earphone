package com.kurulabs.autoearphone;

/** Implemented by RouterService, which Shizuku runs under the shell uid. */
interface IRouter {
    void destroy() = 16777114; // reserved by Shizuku

    /** Registers the policy; returns "" or the error. The policy is dropped when [owner] dies. */
    String start(int deviceType, String address, String name, IBinder owner) = 1;
    void stop() = 2;
    /** Makes a connected device the active A2DP one; returns "" or why not. */
    String activate(String address) = 4;
    /** Connected and active Bluetooth devices, for the log. */
    String bluetoothState() = 5;
    /** `settings get global`, for flags the app may not read itself. */
    String globalSetting(String name) = 6;
    /** Writes uid, permissions, output devices and dumpsys into the pipe, then closes it. */
    oneway void snapshot(in ParcelFileDescriptor pipe) = 3;
}
