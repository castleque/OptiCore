package com.winx.core;

import com.sun.jna.platform.win32.W32Service;
import com.sun.jna.platform.win32.W32ServiceManager;
import com.sun.jna.platform.win32.Winsvc;

/** Windows services: is one running, stop it, start it. Stopping and starting need administrator rights. */
public final class WindowsServices {

    /** How long to wait for a service to stop. */
    private static final long STOP_TIMEOUT_MS = 30_000;

    private WindowsServices() {}

    public static boolean isRunning(String name) {
        try (Handle h = open(name, Winsvc.SERVICE_QUERY_STATUS)) {
            return h.service.queryStatus().dwCurrentState == Winsvc.SERVICE_RUNNING;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Stops the service and waits until it has stopped. False if it could not. */
    public static boolean stop(String name) {
        try (Handle h = open(name, Winsvc.SERVICE_QUERY_STATUS | Winsvc.SERVICE_STOP)) {
            h.service.stopService(STOP_TIMEOUT_MS);
            return true;
        } catch (RuntimeException e) {
            AppLog.warn("Cannot stop service " + name + ": " + e.getMessage());
            return false;
        }
    }

    public static boolean start(String name) {
        try (Handle h = open(name, Winsvc.SERVICE_QUERY_STATUS | Winsvc.SERVICE_START)) {
            h.service.startService();
            return true;
        } catch (RuntimeException e) {
            if (isStarting(name)) return true; // it only takes longer than we waited
            AppLog.warn("Cannot start service " + name + ": " + e.getMessage());
            return false;
        }
    }

    private static boolean isStarting(String name) {
        try (Handle h = open(name, Winsvc.SERVICE_QUERY_STATUS)) {
            int state = h.service.queryStatus().dwCurrentState;
            return state == Winsvc.SERVICE_RUNNING || state == Winsvc.SERVICE_START_PENDING;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Opens a service with only the rights asked for, so that reading works without administrator rights. */
    private static Handle open(String name, int access) {
        W32ServiceManager manager = new W32ServiceManager(Winsvc.SC_MANAGER_CONNECT);
        manager.open(Winsvc.SC_MANAGER_CONNECT);
        try {
            return new Handle(manager, manager.openService(name, access));
        } catch (RuntimeException e) {
            manager.close();
            throw e;
        }
    }

    private record Handle(W32ServiceManager manager, W32Service service) implements AutoCloseable {
        @Override
        public void close() {
            service.close();
            manager.close();
        }
    }
}
