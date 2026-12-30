package casa.cassidy.boldly.term

import android.os.Binder
import android.os.IBinder
import android.os.Messenger
import android.os.Parcel

// A Messenger that lets a message in only when ok(uid of the sender) says so,
// checked before anything the sender wrote is read. A stranger's message is
// dropped without an answer, since answering would mean reading it.
fun guarded(inner: Messenger, ok: (Int) -> Boolean): Messenger = Messenger(Guard(inner.binder, ok))

private class Guard(private val inner: IBinder, private val ok: (Int) -> Boolean) : Binder() {
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean =
        if (code == INTERFACE_TRANSACTION || runCatching { ok(getCallingUid()) }.getOrDefault(false)) inner.transact(code, data, reply, flags) else true
}
