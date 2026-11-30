package com.hypercat.ai.proxy;

import android.net.VpnService;
import android.util.Log;

import io.github.oviron.libmihomo.Clash;
import io.github.oviron.libmihomo.InvokeInterface;
import io.github.oviron.libmihomo.TunInterface;

/**
 * Java ABI adapter for the upstream Kotlin facade.
 *
 * libmihomo-android is built with Kotlin 2.2 metadata while the host app is
 * currently compiled with Kotlin 2.0. Keep the Kotlin-metadata boundary here:
 * javac can consume the stable JVM ABI without forcing a project-wide compiler
 * upgrade. Do not call the upstream facade directly from Kotlin sources.
 */
public final class MihomoNativeBridge {
    private static final String TAG = "HyperCatMihomo";

    private MihomoNativeBridge() {}

    public interface ResultCallback {
        void onResult(String result);
    }

    public static boolean isLoaded() {
        return Clash.INSTANCE.isLoaded();
    }

    public static void load(String nativeLibraryDirectory) {
        Clash.INSTANCE.load(nativeLibraryDirectory);
        Clash.INSTANCE.assertReady();
    }

    public static int bridgeAbi() {
        return Clash.INSTANCE.bridgeABI();
    }

    public static void quickSetup(String initParams, String setupParams, ResultCallback callback) {
        Clash.INSTANCE.quickSetup(initParams, setupParams, new InvokeInterface() {
            @Override
            public void onResult(String result) {
                callback.onResult(result);
            }
        });
    }

    public static void invokeAction(String actionJson, ResultCallback callback) {
        Clash.INSTANCE.invokeAction(actionJson, new InvokeInterface() {
            @Override
            public void onResult(String result) {
                callback.onResult(result);
            }
        });
    }

    public static void startTun(
            int fd,
            VpnService vpnService,
            String device,
            String stack,
            String address,
            String dns,
            int mtu
    ) {
        Clash.INSTANCE.startTUN(fd, new TunInterface() {
            @Override
            public void protect(int socketFd) {
                if (!vpnService.protect(socketFd)) {
                    Log.w(TAG, "Unable to protect mihomo outbound socket fd=" + socketFd);
                }
            }

            @Override
            public String resolverProcess(int protocol, String source, String target, int uid) {
                return "";
            }
        }, device, stack, address, dns, mtu);
    }

    public static String getTraffic(boolean onlyStatisticsProxy) {
        return Clash.INSTANCE.getTraffic(onlyStatisticsProxy);
    }

    public static String getTotalTraffic(boolean onlyStatisticsProxy) {
        return Clash.INSTANCE.getTotalTraffic(onlyStatisticsProxy);
    }

    public static void stopTun() {
        Clash.INSTANCE.stopTun();
    }
}
