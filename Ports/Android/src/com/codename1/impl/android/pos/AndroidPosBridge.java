/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
package com.codename1.impl.android.pos;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import com.codename1.impl.android.AndroidNativeUtil;
import com.codename1.impl.android.IntentResultListener;
import com.codename1.pos.spi.PosBridge;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Android implementation of [PosBridge]: Sunmi's printer service by hand-written
/// binder calls (no Sunmi library), broadcast receivers for scanner intents, and
/// `AndroidNativeUtil.startActivityForResult` for app-to-app payments.
public class AndroidPosBridge implements PosBridge {
    static final String SUNMI_PACKAGE = "woyou.aidlservice.jiuiv5";
    static final String SUNMI_ACTION = "woyou.aidlservice.jiuiv5.IWoyouService";
    static final String SUNMI_DESCRIPTOR = "woyou.aidlservice.jiuiv5.IWoyouService";

    // sendRAWData(in byte[] data, ICallback callback) is the eleventh method of the
    // current IWoyouService.aidl (updateFirmware, getFirmwareStatus, getServiceVersion,
    // printerInit, printerSelfChecking, getPrinterSerialNo, getPrinterVersion,
    // getPrinterModal, getPrintedLength, lineWrap, sendRAWData), so the AIDL compiler
    // assigns it FIRST_CALL_TRANSACTION + 10. Early copies of the file that lack
    // updateFirmware number it one lower; the service shipped on devices is the current one. The callback is optional; we
    // pass null and read success from the reply's exception header instead.
    static final int TRANSACTION_SEND_RAW_DATA = IBinder.FIRST_CALL_TRANSACTION + 10;

    private final Context context;
    private IBinder sunmiService;
    private boolean binding;
    private final List<PendingJob> pending = new ArrayList<PendingJob>();

    /// #### Parameters
    ///
    /// - `context`: the application context
    public AndroidPosBridge(Context context) {
        this.context = context;
    }

    private static Intent sunmiIntent() {
        Intent i = new Intent(SUNMI_ACTION);
        i.setPackage(SUNMI_PACKAGE);
        return i;
    }

    @Override
    public boolean isSunmiPrinterAvailable() {
        try {
            return context.getPackageManager().resolveService(sunmiIntent(), 0) != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public synchronized void sunmiPrintRaw(byte[] data, ResultCallback callback) {
        if (sunmiService != null && sunmiService.isBinderAlive()) {
            send(sunmiService, data, callback);
            return;
        }
        pending.add(new PendingJob(data, callback));
        if (!binding) {
            binding = true;
            boolean ok;
            try {
                ok = context.bindService(sunmiIntent(), new SunmiConnection(), Context.BIND_AUTO_CREATE);
            } catch (RuntimeException e) {
                ok = false;
            }
            if (!ok) {
                binding = false;
                failPending("Could not bind the Sunmi printer service");
            }
        }
    }

    synchronized void connected(IBinder service) {
        sunmiService = service;
        binding = false;
        for (PendingJob j : pending) {
            send(service, j.data, j.callback);
        }
        pending.clear();
    }

    synchronized void disconnected() {
        sunmiService = null;
        failPending("The Sunmi printer service disconnected");
    }

    private void failPending(String message) {
        for (PendingJob j : pending) {
            j.callback.onResult(false, message);
        }
        pending.clear();
    }

    private static void send(IBinder service, byte[] data, ResultCallback callback) {
        Parcel in = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            in.writeInterfaceToken(SUNMI_DESCRIPTOR);
            in.writeByteArray(data);
            in.writeStrongBinder(null);
            service.transact(TRANSACTION_SEND_RAW_DATA, in, reply, 0);
            reply.readException();
            callback.onResult(true, null);
        } catch (Exception e) {
            callback.onResult(false, "Sunmi printer: " + e.getMessage());
        } finally {
            in.recycle();
            reply.recycle();
        }
    }

    private static final class PendingJob {
        final byte[] data;
        final ResultCallback callback;

        PendingJob(byte[] data, ResultCallback callback) {
            this.data = data;
            this.callback = callback;
        }
    }

    private final class SunmiConnection implements ServiceConnection {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            connected(service);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            disconnected();
        }
    }

    @Override
    public Object registerBroadcast(String action, String extraKey, ScanCallback callback) {
        ScanReceiver r = new ScanReceiver(extraKey, callback);
        IntentFilter filter = new IntentFilter(action);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            // Context.RECEIVER_EXPORTED (0x2): the scanner service is another application.
            context.registerReceiver(r, filter, 0x2);
        } else {
            context.registerReceiver(r, filter);
        }
        return r;
    }

    @Override
    public void unregisterBroadcast(Object handle) {
        if (handle instanceof BroadcastReceiver) {
            try {
                context.unregisterReceiver((BroadcastReceiver) handle);
            } catch (IllegalArgumentException e) {
                // already unregistered
            }
        }
    }

    private static final class ScanReceiver extends BroadcastReceiver {
        private final String extraKey;
        private final ScanCallback callback;

        ScanReceiver(String extraKey, ScanCallback callback) {
            this.extraKey = extraKey;
            this.callback = callback;
        }

        @Override
        public void onReceive(Context ctx, Intent intent) {
            String data = intent.getStringExtra(extraKey);
            if (data != null) {
                callback.onScan(data);
            }
        }
    }

    @Override
    public void launchForResult(final String action, final String packageName,
            final Map<String, Object> extras, final IntentCallback callback) {
        android.app.Activity activity = AndroidNativeUtil.getActivity();
        if (activity == null) {
            callback.onError("The application is in the background");
            return;
        }
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Intent intent = new Intent(action);
                if (packageName != null) {
                    intent.setPackage(packageName);
                }
                for (Map.Entry<String, Object> e : extras.entrySet()) {
                    Object v = e.getValue();
                    if (v instanceof Long) {
                        intent.putExtra(e.getKey(), ((Long) v).longValue());
                    } else if (v instanceof Integer) {
                        intent.putExtra(e.getKey(), ((Integer) v).intValue());
                    } else if (v != null) {
                        intent.putExtra(e.getKey(), v.toString());
                    }
                }
                try {
                    AndroidNativeUtil.startActivityForResult(intent, new IntentResultListener() {
                        @Override
                        public void onActivityResult(int requestCode, int resultCode, Intent data) {
                            callback.onResult(resultCode, extrasOf(data));
                        }
                    });
                } catch (RuntimeException e) {
                    callback.onError("Could not start " + action + ": " + e.getMessage());
                    return;
                }
                callback.onStarted();
            }
        });
    }

    static Map<String, String> extrasOf(Intent data) {
        Map<String, String> out = new HashMap<String, String>();
        Bundle b = data == null ? null : data.getExtras();
        if (b != null) {
            for (String k : b.keySet()) {
                Object v = b.get(k);
                if (v != null) {
                    out.put(k, v.toString());
                }
            }
        }
        return out;
    }
}
