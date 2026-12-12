package com.castleque.opticore;

import java.net.Inet4Address;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Addresses of this phone in the networks around it, not in the mobile internet. */
final class Address {

    private Address() {}

    static String local() {
        List<String> out = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                // mobile internet and VPN have no broadcast address
                if (!n.isUp() || n.isLoopback() || n.isPointToPoint()) continue;
                for (InterfaceAddress a : n.getInterfaceAddresses()) {
                    if (a.getAddress() instanceof Inet4Address && a.getBroadcast() != null && a.getAddress().isSiteLocalAddress()) out.add(a.getAddress().getHostAddress());
                }
            }
        } catch (SocketException | NullPointerException e) {
            return "";
        }
        return String.join(", ", out);
    }
}
