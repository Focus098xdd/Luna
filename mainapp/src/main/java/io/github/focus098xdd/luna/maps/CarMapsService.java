package io.github.focus098xdd.luna.maps;

import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import androidx.car.app.CarAppService;
import androidx.car.app.Session;
import androidx.car.app.SessionInfo;
import androidx.car.app.validation.HostValidator;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/** LunaMaps as an Android Auto app, and the map of Luna Auto, which is in the same app and so always allowed. */
public final class CarMapsService extends CarAppService {
    /** Luna Auto as an app of its own; it has to be signed with the same key as Luna. */
    private static final String F_AUTO = "app.fauto.car";

    /** Only Google's hosts and our own may connect: they see where the device is and the saved places. */
    @SuppressLint("PrivateResource") // the library's list of Google's hosts, meant for this
    @Override public HostValidator createHostValidator() {
        HostValidator.Builder builder = new HostValidator.Builder(this)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample);
        String key = signingKey();
        if (key != null) builder.addAllowedHost(F_AUTO, key);
        return builder.build();
    }

    /** The SHA-256 of the certificate Luna is signed with, or null. */
    private String signingKey() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null;
        try {
            Signature[] signers = getPackageManager().getPackageInfo(getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES)
                    .signingInfo.getApkContentsSigners();
            StringBuilder hex = new StringBuilder();
            for (byte part : MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray())) {
                hex.append(String.format(Locale.ROOT, "%02x", part));
            }
            return hex.toString();
        } catch (PackageManager.NameNotFoundException | NoSuchAlgorithmException e) {
            return null;
        }
    }

    @Override public Session onCreateSession(SessionInfo info) {
        return new CarMapsSession();
    }
}
