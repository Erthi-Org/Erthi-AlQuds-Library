package org.alquds.library;

import android.app.Service;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.RemoteException;

import java.io.IOException;

/** Parses user PDFs in an isolated process with access only to the supplied read descriptor. */
public final class PdfRenderService extends Service {
    static final int INSPECT = -1;
    static final int SEARCH = -2;
    static final String QUERY = "query";
    static final String DESCRIPTOR = "descriptor";
    static final String RESULT = "result";
    static final String ACCEPTED = "accepted";
    static final String RESTARTING = "restarting";
    private static final int MAX_PAGES = 10_000;
    private final Messenger messenger = new Messenger(new Handler(Looper.getMainLooper(), this::handleRequest));

    @Override public IBinder onBind(Intent intent) {
        return messenger.getBinder();
    }

    private boolean handleRequest(Message request) {
        ParcelFileDescriptor input = request.getData().getParcelable(DESCRIPTOR);
        Bundle result = new Bundle();
        if (input == null || request.replyTo == null) {
            if (input != null) closeInput(input);
            return true;
        }

        PdfRenderer renderer;
        try {
            renderer = new PdfRenderer(input);
        } catch (IOException | RuntimeException error) {
            closeInput(input);
            // Older PdfRenderer finalizers can unbalance PDFium initialization after a
            // failed constructor. Retire this isolated process before opening another PDF.
            result.putBoolean(RESTARTING, true);
            send(request, result);
            Process.killProcess(Process.myPid());
            return true;
        }

        Bitmap bitmap = null;
        try (PdfRenderer document = renderer) {
            int pages = document.getPageCount();
            if (pages < 1 || pages > MAX_PAGES) {
                send(request, result);
                return true;
            }
            if (request.arg1 == SEARCH) {
                String query = request.getData().getString(QUERY);
                if (Build.VERSION.SDK_INT < 35 || query == null || query.length() > 120) {
                    send(request, result);
                    return true;
                }
                PdfTextSearch.scan(document, query, result);
            } else {
                int index = request.arg1 == INSPECT ? 0 : request.arg1;
                try (PdfRenderer.Page page = document.openPage(index)) {
                    if (request.arg1 == INSPECT) {
                        result.putInt(RESULT, pages);
                    } else {
                        float scale = Math.min(1600f / page.getWidth(), 2400f / page.getHeight());
                        int width = Math.max(1, Math.round(page.getWidth() * scale));
                        int height = Math.max(1, Math.round(page.getHeight() * scale));
                        bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                        bitmap.eraseColor(Color.WHITE);
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        result.putParcelable(RESULT, bitmap);
                    }
                }
            }
            result.putBoolean(ACCEPTED, true);
        } catch (RuntimeException error) {
            result.clear();
        }
        send(request, result);
        if (bitmap != null) bitmap.recycle();
        return true;
    }

    private void send(Message request, Bundle result) {
        Message response = Message.obtain();
        response.setData(result);
        try {
            request.replyTo.send(response);
        } catch (RemoteException ignored) {
            // Import or navigation can be cancelled before rendering completes.
        }
    }

    private void closeInput(ParcelFileDescriptor input) {
        try {
            input.close();
        } catch (IOException ignored) {
            // Nothing else retains this received descriptor.
        }
    }
}
