package com.winx.tools.transfer.proto;

/**
 * A paired device.
 *
 * @param id      32 hexadecimal digits, the same for the whole life of the installation
 * @param secret  known only to the two devices
 * @param address where it was the last time
 */
public record Device(String id, String name, byte[] secret, String address) {

    public Device at(String newName, String newAddress) {
        return new Device(id, newName, secret, newAddress);
    }
}
