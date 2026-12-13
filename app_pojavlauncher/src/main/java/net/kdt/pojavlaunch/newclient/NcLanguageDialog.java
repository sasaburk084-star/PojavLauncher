package net.kdt.pojavlaunch.newclient;

import android.app.Activity;

import androidx.appcompat.app.AlertDialog;

import net.kdt.pojavlaunch.R;

/**
 * Диалог выбора языка лаунчера. Выбор сохраняется в {@link NcLanguage} и
 * применяется к интерфейсу и к Minecraft.
 */
public final class NcLanguageDialog {
    private NcLanguageDialog() {}

    /**
     * @param onPicked вызывается после сохранения выбора (обычно
     *                 {@code activity::recreate}).
     */
    public static void show(final Activity activity, final Runnable onPicked) {
        final String[] codes = NcLanguage.codes();
        String[] labels = NcLanguage.labels(activity);
        int checked = NcLanguage.indexOf(NcLanguage.get(activity));

        new AlertDialog.Builder(activity)
                .setTitle(R.string.nc_language_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    NcLanguage.set(activity, codes[which]);
                    dialog.dismiss();
                    if (onPicked != null) onPicked.run();
                })
                .setNegativeButton(R.string.nc_cancel, null)
                .show();
    }
}
