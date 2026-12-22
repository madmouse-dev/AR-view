package com.arview.cardboard.telemetry;

import android.util.Log;

import com.google.android.datatransport.runtime.EventInternal;
import com.google.android.datatransport.runtime.backends.BackendFactory;
import com.google.android.datatransport.runtime.backends.BackendRequest;
import com.google.android.datatransport.runtime.backends.BackendResponse;
import com.google.android.datatransport.runtime.backends.CreationContext;
import com.google.android.datatransport.runtime.backends.TransportBackend;

/**
 * Replaces Google's CCT transport backend for MediaPipe's usage metrics.
 *
 * MediaPipe Tasks (tasks-core 0.10.14) bundles a datatransport client that
 * uploads performance metrics to Google. This app is fully offline, so the
 * CCT backend entry in AndroidManifest.xml is replaced with this no-op
 * factory. Events are acknowledged locally and dropped.
 */
public final class NoopBackendFactory implements BackendFactory {
    private static final String TAG = "ARViewPrivacy";
    private static boolean logged;

    public NoopBackendFactory() {
    }

    @Override
    public TransportBackend create(CreationContext context) {
        if (!logged) {
            logged = true;
            Log.i(TAG, "MediaPipe telemetry backend disabled");
        }
        return new TransportBackend() {
            @Override
            public EventInternal decorate(EventInternal eventInternal) {
                return eventInternal;
            }

            @Override
            public BackendResponse send(BackendRequest backendRequest) {
                return BackendResponse.ok(0L);
            }
        };
    }
}
