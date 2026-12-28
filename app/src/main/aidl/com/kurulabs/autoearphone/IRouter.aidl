package com.kurulabs.autoearphone;

/** Implemented by RouterService, which Shizuku runs under the shell uid. */
interface IRouter {
    void destroy() = 16777114; // reserved by Shizuku

    /** Registers the policy; returns "" or the error. The policy is dropped when [owner] dies. */
    String start(int deviceType, String address, String name, IBinder owner) = 1;
    void stop() = 2;
    /** Writes uid, permissions, output devices and dumpsys into the pipe, then closes it. */
    oneway void snapshot(in ParcelFileDescriptor pipe) = 3;
}
