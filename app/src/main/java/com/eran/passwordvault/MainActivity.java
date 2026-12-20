package com.eran.passwordvault;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.concurrent.Executor;

import javax.crypto.Cipher;

public class MainActivity extends Activity {

    private static final int BG = 0xFF0F172A;
    private static final int CARD = 0xFF1E293B;
    private static final int ACCENT = 0xFF38BDF8;
    private static final int TEXT = 0xFFF1F5F9;
    private static final int MUTED = 0xFF94A3B8;
    private static final int DANGER = 0xFFF87171;

    private Vault vault;
    private LinearLayout listLayout;
    private TextView emptyText;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Block screenshots and hide content in the recents preview.
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE);
        vault = new Vault(this);
        setContentView(buildUi());
        refreshList();
        checkLockScreen();
    }

    // ---------- UI ----------

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private TextView label(String text, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(20), dp(28), dp(20), dp(20));

        TextView title = label("🔐 כספת סיסמאות", 28, TEXT, true);
        root.addView(title);

        TextView subtitle = label("הסיסמאות מוצפנות בטלפון. לחיצה על שם תבקש זיהוי (פנים / טביעת אצבע / קוד) לפני החשיפה.",
                14, MUTED, false);
        subtitle.setPadding(0, dp(8), 0, dp(20));
        root.addView(subtitle);

        Button add = new Button(this);
        add.setText("➕ הוספת סיסמא");
        add.setTextSize(17);
        add.setTextColor(0xFF082F49);
        add.setTypeface(Typeface.DEFAULT_BOLD);
        add.setBackground(rounded(ACCENT, 14));
        add.setPadding(dp(16), dp(14), dp(16), dp(14));
        add.setOnClickListener(v -> showAddDialog());
        root.addView(add);

        emptyText = label("אין עדיין סיסמאות שמורות.\nלחצו על ״הוספת סיסמא״ כדי להתחיל.", 16, MUTED, false);
        emptyText.setGravity(Gravity.CENTER);
        emptyText.setPadding(0, dp(40), 0, 0);
        root.addView(emptyText);

        ScrollView scroll = new ScrollView(this);
        listLayout = new LinearLayout(this);
        listLayout.setOrientation(LinearLayout.VERTICAL);
        listLayout.setPadding(0, dp(16), 0, dp(8));
        scroll.addView(listLayout);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(scroll, lp);

        TextView footer = label("האפליקציה עובדת בלי אינטרנט. אין גיבוי בענן — אם תסירו את נעילת המסך או תוסיפו טביעת אצבע חדשה, הסיסמאות עלולות להפוך לבלתי ניתנות לפענוח.",
                12, MUTED, false);
        footer.setPadding(0, dp(12), 0, 0);
        root.addView(footer);
        return root;
    }

    private void refreshList() {
        listLayout.removeAllViews();
        List<Vault.Entry> entries = vault.load();
        emptyText.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
        for (Vault.Entry e : entries) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(rounded(CARD, 14));
            row.setPadding(dp(16), dp(14), dp(8), dp(14));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(10);
            row.setLayoutParams(rlp);

            TextView name = label("🔑  " + e.name, 18, TEXT, false);
            name.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(name);

            Button del = new Button(this);
            del.setText("מחיקה");
            del.setTextColor(DANGER);
            del.setBackgroundColor(Color.TRANSPARENT);
            del.setOnClickListener(v -> confirmDelete(e));
            row.addView(del);

            row.setOnClickListener(v -> reveal(e));
            listLayout.addView(row);
        }
    }

    private EditText input(String hint, boolean password) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(MUTED);
        et.setTextColor(TEXT);
        et.setTextSize(17);
        et.setBackground(rounded(CARD, 10));
        et.setPadding(dp(14), dp(12), dp(14), dp(12));
        et.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        et.setTextDirection(View.TEXT_DIRECTION_RTL);
        if (password) {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        } else {
            et.setInputType(InputType.TYPE_CLASS_TEXT);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        et.setLayoutParams(lp);
        return et;
    }

    private LinearLayout dialogBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setBackgroundColor(BG);
        box.setPadding(dp(20), dp(16), dp(20), dp(8));
        return box;
    }

    private AlertDialog.Builder dialog(String title) {
        return new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(title);
    }

    // ---------- Add ----------

    private void showAddDialog() {
        if (!ensureLockScreen()) return;
        LinearLayout box = dialogBox();
        EditText nameInput = input("שם (למשל: בנק, ג׳ימייל, כללית)", false);
        EditText passInput = input("הסיסמא", true);
        CheckBox show = new CheckBox(this);
        show.setText("הצגת הסיסמא בזמן ההקלדה");
        show.setTextColor(MUTED);
        show.setOnCheckedChangeListener((b, checked) -> {
            int pos = passInput.getSelectionStart();
            passInput.setInputType(InputType.TYPE_CLASS_TEXT | (checked
                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            passInput.setSelection(Math.max(0, pos));
        });
        box.addView(nameInput);
        box.addView(passInput);
        box.addView(show);

        dialog("הוספת סיסמא")
                .setView(box)
                .setPositiveButton("שמירה", (d, w) -> {
                    String name = nameInput.getText().toString().trim();
                    String pass = passInput.getText().toString();
                    if (name.isEmpty() || pass.isEmpty()) {
                        toast("צריך למלא שם וסיסמא");
                        return;
                    }
                    for (Vault.Entry e : vault.load()) {
                        if (e.name.equalsIgnoreCase(name)) {
                            dialog("השם כבר קיים")
                                    .setMessage("כבר יש סיסמא בשם ״" + name + "״. להחליף אותה בחדשה?")
                                    .setPositiveButton("החלפה", (d2, w2) -> encryptAndSave(name, pass))
                                    .setNegativeButton("ביטול", null)
                                    .show();
                            return;
                        }
                    }
                    encryptAndSave(name, pass);
                })
                .setNegativeButton("ביטול", null)
                .show();
    }

    private void encryptAndSave(String name, String password) {
        try {
            Cipher cipher = vault.encryptCipher();
            authenticate(cipher, "שמירת סיסמא", "אשרו בזיהוי כדי להצפין ולשמור את ״" + name + "״",
                    authedCipher -> {
                        try {
                            Vault.Entry entry = vault.encryptWith(authedCipher, name, password);
                            List<Vault.Entry> entries = vault.load();
                            entries.removeIf(e -> e.name.equalsIgnoreCase(name));
                            entries.add(entry);
                            vault.save(entries);
                            refreshList();
                            toast("הסיסמא נשמרה מוצפנת ✓");
                        } catch (Exception e) {
                            toast("השמירה נכשלה");
                        }
                    });
        } catch (Exception e) {
            toast("שגיאת הצפנה — ייתכן שנעילת המסך שונתה");
        }
    }

    // ---------- Reveal ----------

    private void reveal(Vault.Entry entry) {
        if (!ensureLockScreen()) return;
        try {
            Cipher cipher = vault.decryptCipher(entry);
            authenticate(cipher, "חשיפת סיסמא", "אשרו בזיהוי כדי לראות את הסיסמא של ״" + entry.name + "״",
                    authedCipher -> {
                        try {
                            String plain = vault.decryptWith(authedCipher, entry);
                            showRevealed(entry.name, plain);
                        } catch (Exception e) {
                            toast("הפענוח נכשל — ייתכן שנעילת המסך או טביעת האצבע שונו");
                        }
                    });
        } catch (Exception e) {
            toast("המפתח אינו זמין — ייתכן שנעילת המסך שונתה והסיסמאות אינן ניתנות לפענוח");
        }
    }

    private void showRevealed(String name, String password) {
        LinearLayout box = dialogBox();
        TextView pass = label(password, 22, TEXT, true);
        pass.setTextIsSelectable(true);
        pass.setGravity(Gravity.CENTER);
        pass.setBackground(rounded(CARD, 10));
        pass.setPadding(dp(14), dp(16), dp(14), dp(16));
        // Passwords are usually Latin: keep LTR so characters display in order.
        pass.setTextDirection(View.TEXT_DIRECTION_LTR);
        box.addView(pass);
        TextView note = label("הסיסמא תוסתר אוטומטית בעוד 30 שניות.", 13, MUTED, false);
        note.setPadding(0, dp(10), 0, 0);
        box.addView(note);

        AlertDialog dlg = dialog(name)
                .setView(box)
                .setPositiveButton("📋 העתקה", (d, w) -> copyToClipboard(password))
                .setNegativeButton("הסתרה", null)
                .create();
        dlg.show();
        handler.postDelayed(() -> {
            if (dlg.isShowing()) dlg.dismiss();
        }, 30_000);
    }

    private void copyToClipboard(String password) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("password", password));
        toast("הועתק. הלוח ינוקה בעוד דקה.");
        handler.postDelayed(() -> {
            try {
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0
                        && password.contentEquals(clip.getItemAt(0).coerceToText(this))) {
                    cm.clearPrimaryClip();
                }
            } catch (Exception ignored) {
            }
        }, 60_000);
    }

    // ---------- Delete ----------

    private void confirmDelete(Vault.Entry entry) {
        dialog("מחיקת סיסמא")
                .setMessage("למחוק את הסיסמא של ״" + entry.name + "״? אי אפשר לשחזר אותה אחר כך.")
                .setPositiveButton("מחיקה", (d, w) -> {
                    try {
                        List<Vault.Entry> entries = vault.load();
                        entries.removeIf(e -> e.name.equals(entry.name)
                                && e.dataBase64.equals(entry.dataBase64));
                        vault.save(entries);
                        refreshList();
                        toast("נמחק");
                    } catch (Exception e) {
                        toast("המחיקה נכשלה");
                    }
                })
                .setNegativeButton("ביטול", null)
                .show();
    }

    // ---------- Authentication ----------

    private interface AuthSuccess {
        void onSuccess(Cipher cipher);
    }

    private void authenticate(Cipher cipher, String title, String subtitle, AuthSuccess success) {
        Executor executor = r -> handler.post(r);
        BiometricPrompt prompt = new BiometricPrompt.Builder(this)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG
                                | BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                .build();
        prompt.authenticate(new BiometricPrompt.CryptoObject(cipher),
                new CancellationSignal(), executor,
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                        Cipher c = result.getCryptoObject().getCipher();
                        success.onSuccess(c != null ? c : cipher);
                    }

                    @Override
                    public void onAuthenticationError(int errorCode, CharSequence errString) {
                        if (errorCode != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                                && errorCode != BiometricPrompt.BIOMETRIC_ERROR_CANCELED) {
                            toast("הזיהוי נכשל: " + errString);
                        }
                    }
                });
    }

    private boolean ensureLockScreen() {
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        if (km == null || !km.isDeviceSecure()) {
            dialog("נדרשת נעילת מסך")
                    .setMessage("כדי לשמור סיסמאות בצורה מאובטחת, חייבת להיות בטלפון נעילת מסך (קוד, תבנית, טביעת אצבע או פנים).\n\nהגדירו נעילת מסך בהגדרות הטלפון ואז חזרו לכאן.")
                    .setPositiveButton("הבנתי", null)
                    .show();
            return false;
        }
        return true;
    }

    private void checkLockScreen() {
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        if (km == null || !km.isDeviceSecure()) {
            ensureLockScreen();
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
