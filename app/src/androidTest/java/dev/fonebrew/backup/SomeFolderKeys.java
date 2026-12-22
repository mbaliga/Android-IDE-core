package dev.fonebrew.backup;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/** Hands out {@link SomeFolder} the way the folder picker does when someone taps "Use this folder", or takes it back. */
public class SomeFolderKeys extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        Uri tree = Uri.parse(intent.getStringExtra("tree"));
        int access = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        if (intent.getBooleanExtra("give", true)) {
            context.grantUriPermission(intent.getStringExtra("to"), tree, access | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        } else {
            context.revokeUriPermission(tree, access);
        }
        setResultCode(1);
    }
}
