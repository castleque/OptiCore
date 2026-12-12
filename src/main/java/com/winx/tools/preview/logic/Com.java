package com.winx.tools.preview.logic;

import com.sun.jna.Function;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Guid;
import com.sun.jna.ptr.PointerByReference;

/** A COM object called by the position of the method in its interface. */
final class Com implements AutoCloseable {

    final Pointer self;

    Com(Pointer self) {
        this.self = self;
    }

    /** @return the HRESULT: 0 or more = success */
    int call(int method, Object... args) {
        Object[] all = new Object[args.length + 1];
        all[0] = self;
        System.arraycopy(args, 0, all, 1, args.length);
        Pointer f = self.getPointer(0).getPointer((long) method * Native.POINTER_SIZE);
        return Function.getFunction(f, Function.ALT_CONVENTION).invokeInt(all);
    }

    /** The call has to succeed. */
    void must(int method, Object... args) {
        check(call(method, args));
    }

    static void check(int hr) {
        if (hr < 0) throw new IllegalStateException("HRESULT " + Integer.toHexString(hr));
    }

    Com query(Guid.IID iid) {
        PointerByReference p = new PointerByReference();
        return call(0, iid, p) == 0 && p.getValue() != null ? new Com(p.getValue()) : null;
    }

    @Override
    public void close() {
        call(2); // Release
    }
}
