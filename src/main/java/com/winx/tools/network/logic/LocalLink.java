package com.winx.tools.network.logic;

/**
 * The part between the computer and the router, measured along with a test.
 *
 * @param wifi           null on a cable or when Windows does not tell
 * @param routerMs       median ping to the router; null when it did not answer (some routers do not)
 * @param routerLossPct  100 when the router did not answer at all
 * @param hotspot        the internet comes from a phone
 */
public record LocalLink(WifiInfo wifi, String gateway, Double routerMs, double routerJitterMs, double routerLossPct,
                        boolean hotspot) {

    public static LocalLink of(WifiInfo wifi, String gateway, LatencyTest.Result router) {
        return new LocalLink(wifi, gateway, router == null ? null : router.medianMs(),
                router == null ? 0 : router.jitterMs(), router == null ? 100 : router.lossPct(), LocalNet.hotspot(gateway));
    }
}
