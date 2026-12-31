package com.atlascompany.aura;

import android.net.Uri;

import androidx.media3.common.C;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;

import com.atlascompany.aura.link.PhoneBrowser;
import com.atlascompany.aura.link.Requester;

import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * Plays a file that stays on the other device, piece by piece, from wherever the player asks. A lost
 * connection is an ordinary read error: the player keeps what it has and asks again from there.
 */
final class RemoteSource extends BaseDataSource {
    static Uri uri(Remote file) {
        return new Uri.Builder().scheme("aura").authority(file.device).appendPath(file.rel).build();
    }

    /** One player's sources share one line to the other device. */
    static final class Factory implements DataSource.Factory {
        private PhoneBrowser own;
        private boolean closed;

        @Override public DataSource createDataSource() { return new RemoteSource(this); }

        private synchronized Requester line(String device) throws IOException {
            if (closed) throw new IOException("Closed");
            if (!device.equals(Devices.LINK)) return Devices.requester(device);
            if (own == null || !own.connected()) {
                try {
                    own = LinkSession.another();
                    // A film should notice a dead line quickly and open a new one.
                    own.patience(8000);
                } catch (Exception e) {
                    throw new IOException(e.getMessage(), e);
                }
            }
            return own;
        }

        synchronized void close() {
            closed = true;
            if (own != null) own.close();
        }
    }

    private final Factory factory;
    private Uri uri;
    private String device, path;
    private byte[] piece;
    private int used;
    private long at, left;
    private boolean opened;

    private RemoteSource(Factory factory) {
        super(true);
        this.factory = factory;
    }

    @Override public long open(DataSpec spec) throws IOException {
        uri = spec.uri;
        device = uri.getAuthority();
        path = uri.getPathSegments().get(0);
        at = spec.position;
        transferInitializing(spec);
        long size = fetch();
        if (at > size) throw new FileNotFoundException("The file changed");
        left = spec.length == C.LENGTH_UNSET ? size - at : Math.min(spec.length, size - at);
        opened = true;
        transferStarted(spec);
        return left;
    }

    /** Fetches the piece that starts at the current place and returns the size of the whole file. */
    private long fetch() throws IOException {
        Requester line = factory.line(device);
        Requester.Piece got;
        try {
            got = line.read(path, at);
        } catch (Requester.Refused no) {
            // Asking again would not help.
            throw new FileNotFoundException(no.getMessage());
        }
        piece = got.bytes;
        used = 0;
        return got.size;
    }

    @Override public int read(byte[] buffer, int offset, int length) throws IOException {
        if (length == 0) return 0;
        if (left == 0) return C.RESULT_END_OF_INPUT;
        if (used == piece.length) {
            fetch();
            if (piece.length == 0) throw new FileNotFoundException("The file changed");
        }
        int n = (int) Math.min(left, Math.min(length, piece.length - used));
        System.arraycopy(piece, used, buffer, offset, n);
        used += n;
        at += n;
        left -= n;
        bytesTransferred(n);
        return n;
    }

    @Override public Uri getUri() { return uri; }

    @Override public void close() {
        piece = null;
        uri = null;
        if (opened) {
            opened = false;
            transferEnded();
        }
    }
}
