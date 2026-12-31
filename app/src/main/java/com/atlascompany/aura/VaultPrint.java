package com.atlascompany.aura;

import android.app.Activity;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.widget.Toast;

import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Fingerprint as a second door to the Vault: its key is sealed by the phone's secure hardware. */
final class VaultPrint {
    private static final String ALIAS = "aura_vault", STORE = "vault_print";

    static boolean available(Activity a) {
        if (Build.VERSION.SDK_INT < 29) return false;
        BiometricManager m = a.getSystemService(BiometricManager.class);
        return m != null && m.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS;
    }

    static boolean on(Activity a) { return Ui.prefs(a).getString(STORE, null) != null; }

    static void off(Activity a) { Ui.prefs(a).edit().remove(STORE).apply(); }

    static void turnOn(Activity a, byte[] master, Runnable done) {
        try {
            KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setUserAuthenticationRequired(true)
                    .build());
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, g.generateKey());
            ask(a, c, ready -> {
                byte[] sealed = ready.doFinal(master);
                Ui.prefs(a).edit().putString(STORE, Base64.encodeToString(ready.getIV(), Base64.NO_WRAP) + " "
                        + Base64.encodeToString(sealed, Base64.NO_WRAP)).apply();
                done.run();
            });
        } catch (Exception e) {
            failed(a);
        }
    }

    static void unlock(Activity a, Runnable done) {
        try {
            String[] kept = Ui.prefs(a).getString(STORE, "").split(" ");
            KeyStore store = KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, (SecretKey) store.getKey(ALIAS, null),
                    new GCMParameterSpec(128, Base64.decode(kept[0], Base64.NO_WRAP)));
            ask(a, c, ready -> {
                if (Vault.unlockWith(ready.doFinal(Base64.decode(kept[1], Base64.NO_WRAP)))) done.run();
                else {
                    off(a);
                    failed(a);
                }
            });
        } catch (Exception e) {
            // A new fingerprint was added to the phone, which voids the key: the password still works.
            off(a);
            failed(a);
        }
    }

    private interface Use { void use(Cipher ready) throws Exception; }

    private static void ask(Activity a, Cipher cipher, Use use) {
        if (Build.VERSION.SDK_INT < 29) return;
        new BiometricPrompt.Builder(a)
                .setTitle(L.t("Vault"))
                .setNegativeButton(L.t("Use password"), a.getMainExecutor(), (d, w) -> { })
                .build()
                .authenticate(new BiometricPrompt.CryptoObject(cipher), new CancellationSignal(), a.getMainExecutor(),
                        new BiometricPrompt.AuthenticationCallback() {
                            @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                                try {
                                    use.use(result.getCryptoObject().getCipher());
                                } catch (Exception e) {
                                    failed(a);
                                }
                            }
                        });
    }

    private static void failed(Activity a) {
        Toast.makeText(a, L.t("Fingerprint did not work. Use the password."), Toast.LENGTH_LONG).show();
    }
}
