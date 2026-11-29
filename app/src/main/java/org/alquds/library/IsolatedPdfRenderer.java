package org.alquds.library;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

final class IsolatedPdfRenderer {
    private static final Object REQUEST_LOCK = new Object();
    private static final int BIND_TIMEOUT_SECONDS = 10;
    private static final int RENDER_TIMEOUT_SECONDS = 25;

    private IsolatedPdfRenderer() {}

    static int pageCount(Context context, File file) throws IOException {
        return request(context, file, PdfRenderService.INSPECT, null).getInt(PdfRenderService.RESULT);
    }

    static Bitmap render(Context context, File file, int page) throws IOException {
        Bitmap bitmap = request(context, file, page, null).getParcelable(PdfRenderService.RESULT);
        if (bitmap == null) throw new IOException("PDF renderer returned no image");
        return bitmap;
    }

    static PdfTextSearch search(Context context, File file, String query) throws IOException {
        if (android.os.Build.VERSION.SDK_INT < 35) throw new IOException("PDF search needs Android 15");
        return PdfTextSearch.from(request(context, file, PdfRenderService.SEARCH, query));
    }

    private static Bundle request(Context context, File file, int page, String query) throws IOException {
        synchronized (REQUEST_LOCK) {
            Context app = context.getApplicationContext();
            CountDownLatch connected = new CountDownLatch(1);
            CountDownLatch finished = new CountDownLatch(1);
            CountDownLatch disconnected = new CountDownLatch(1);
            AtomicReference<IBinder> service = new AtomicReference<>();
            AtomicReference<Bundle> response = new AtomicReference<>();
            ServiceConnection connection = new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                    service.set(binder);
                    connected.countDown();
                }

                @Override public void onServiceDisconnected(ComponentName name) {
                    disconnected.countDown();
                    finished.countDown();
                }
            };
            Intent intent = new Intent(app, PdfRenderService.class);
            if (!app.bindService(intent, connection, Context.BIND_AUTO_CREATE)) {
                throw new IOException("PDF renderer unavailable");
            }
            try {
                if (!connected.await(BIND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    throw new IOException("PDF renderer connection timed out");
                }

                Messenger callback = new Messenger(new Handler(Looper.getMainLooper(), reply -> {
                    response.set(reply.getData());
                    finished.countDown();
                    return true;
                }));
                IBinder binder = service.get();
                IBinder.DeathRecipient death = () -> {
                    disconnected.countDown();
                    finished.countDown();
                };
                binder.linkToDeath(death, 0);
                try (ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)) {
                    Message request = Message.obtain();
                    request.arg1 = page;
                    request.replyTo = callback;
                    request.getData().putParcelable(PdfRenderService.DESCRIPTOR, descriptor);
                    if (query != null) request.getData().putString(PdfRenderService.QUERY, query);
                    new Messenger(binder).send(request);
                    if (!finished.await(RENDER_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                        throw new IOException("PDF processing timed out");
                    }
                    Bundle result = response.get();
                    if (result == null || !result.getBoolean(PdfRenderService.ACCEPTED)) {
                        if (result != null && result.getBoolean(PdfRenderService.RESTARTING)) {
                            disconnected.await(BIND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                        }
                        throw new IOException("PDF renderer rejected the document");
                    }
                    return result;
                } finally {
                    binder.unlinkToDeath(death, 0);
                }
            } catch (RemoteException error) {
                throw new IOException("PDF renderer disconnected", error);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException("PDF processing interrupted", error);
            } finally {
                app.unbindService(connection);
            }
        }
    }
}
