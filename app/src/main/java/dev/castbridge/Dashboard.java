package dev.castbridge;

import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

import static android.view.ViewGroup.LayoutParams.*;

final class Dashboard extends LinearLayout {
    static final int INK = 0xff102849, BLUE = 0xff244edb, PAPER = 0xfff2f6fc,
        MINT = 0xff62ebd0, SLATE = 0xff506481, WHITE = 0xffffffff, RED = 0xffb02642;
    final LinearLayout home, remote, choices, session, castPanel, volume, playback, seek;
    final TextView heading, hint, link, stop, send, play, mute, receiver, connect, network;
    final TextView transmitTab, remoteTab, stopRemote, wifiSettings;
    final ScrollView scroll;

    Dashboard(Main activity) {
        super(activity);
        setOrientation(VERTICAL);
        setBackgroundColor(PAPER);
        LinearLayout header = row(this, 0);
        pad(header, 20, 8);
        ImageView mark = icon(header, R.drawable.cast_tv, 32);
        mark.setPadding(0, 0, dp(4), 0);
        weight(text(header, "CastBridge", 21, INK, true));
        connect = button(header, "Conectar TV", WHITE, BLUE, v -> activity.connect());

        scroll = new ScrollView(activity);
        addView(scroll, new LayoutParams(MATCH_PARENT, 0, 1));
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(VERTICAL);
        scroll.addView(body);
        int side = Math.max(dp(18), (getResources().getDisplayMetrics().widthPixels - dp(560))/2);
        body.setPadding(side, dp(8), side, dp(20));
        home = column(body, 0);
        LinearLayout hero = row(home, 0);
        hero.setBackground(shape(INK, 24));
        pad(hero, 16, 16);
        LinearLayout intro = column(hero, 0);
        weight(intro);
        network = text(intro, "", 13, MINT, true);
        heading = text(intro, "", 23, WHITE, true);
        top(heading, 6);
        hint = text(intro, "", 14, PAPER, false);
        top(hint, 6);
        icon(hero, R.drawable.scene, getResources().getConfiguration().screenWidthDp < 360 ? 90 : 126);

        wifiSettings = button(home, "Abrir ajustes de Wi-Fi", BLUE, WHITE, v ->
            activity.startActivity(new android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)));
        top(wifiSettings, 10);
        choices = column(home, 20);
        text(choices, "¿Qué quieres compartir?", 21, INK, true);
        action(choices, R.drawable.gallery, "Elegir foto o video",
            "Reproduce un archivo y sigue usando el teléfono en privado.", v -> activity.pick());
        action(choices, R.drawable.phone, "Compartir pantalla",
            android.os.Build.VERSION.SDK_INT >= 29 ? "Elige si quieres incluir el audio de tus apps."
                : "En esta versión de Android se comparte sin audio.", v -> activity.screen());

        session = column(home, 12);
        stop = button(session, "Detener transmisión", RED, WHITE, v -> activity.stopSharing());
        send = button(session, "Enviar a Cast", BLUE, WHITE, v -> activity.sendFile());
        top(send, 10);
        LinearLayout local = panel(session);
        text(local, "Enlace para la TV", 18, INK, true);
        text(local, "Escribe esta dirección en el navegador de la TV o en el receptor de CastBridge para Roku.", 15, SLATE, false);
        link = text(local, "", 16, INK, true);
        link.setTextIsSelectable(true);
        pad(link, 0, 12);
        button(local, "Copiar enlace", PAPER, BLUE, v -> activity.copyLink());
        TextView notice = text(home, "Usa una red de confianza. Quien tenga el enlace podrá ver el contenido sin cifrar hasta que detengas la transmisión.", 14, SLATE, false);
        pad(notice, 4, 16);

        remote = column(body, 0);
        text(remote, "Mando a distancia", 24, INK, true);
        stopRemote = button(remote, "Detener transmisión", RED, WHITE, v -> activity.stopSharing());
        top(stopRemote, 12);
        castPanel = panel(remote);
        text(castPanel, "Google Cast", 19, INK, true);
        receiver = text(castPanel, "", 15, SLATE, false);
        pad(receiver, 0, 8);
        playback = column(castPanel, 4);
        play = button(playback, "", BLUE, WHITE, v -> activity.togglePlay());
        seek = row(playback, 10);
        pair(seek, "−10 s", v -> activity.skip(-10000), "+10 s", v -> activity.skip(10000));
        volume = column(castPanel, 12);
        pair(row(volume, 0), "Volumen −", v -> activity.volume(-.05), "Volumen +", v -> activity.volume(.05));
        mute = button(volume, "", PAPER, BLUE, v -> activity.volume(0));
        top(mute, 10);

        LinearLayout tabs = row(this, 0);
        tabs.setBackgroundColor(WHITE);
        pad(tabs, 12, 8);
        transmitTab = tab(tabs, "Transmitir", R.drawable.cast_tv, false);
        remoteTab = tab(tabs, "Mando", R.drawable.control, true);
        showRemote(false);
    }

    private TextView tab(LinearLayout parent, String title, int icon, boolean controls) {
        TextView view = button(parent, title, WHITE, BLUE, v -> showRemote(controls));
        view.setCompoundDrawablesWithIntrinsicBounds(0, icon, 0, 0);
        view.setTextSize(14);
        weight(view);
        return view;
    }

    void showRemote(boolean controls) {
        home.setVisibility(controls ? GONE : VISIBLE);
        remote.setVisibility(controls ? VISIBLE : GONE);
        for (TextView tab : new TextView[]{transmitTab, remoteTab}) {
            boolean selected = (tab == remoteTab) == controls;
            tab.setSelected(selected);
            tab.setTextColor(selected ? BLUE : SLATE);
            touch(tab, selected ? PAPER : WHITE);
        }
        scroll.scrollTo(0, 0);
    }

    private void action(LinearLayout parent, int icon, String title, String subtitle, OnClickListener listener) {
        LinearLayout card = row(parent, 12);
        touch(card, WHITE);
        pad(card, 14, 18);
        ImageView image = icon(card, icon, 46);
        image.setBackground(shape(PAPER, 14));
        image.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout copy = column(card, 0);
        weight(copy);
        pad(copy, 12, 0);
        text(copy, title, 18, INK, true);
        top(text(copy, subtitle, 14, SLATE, false), 4);
        icon(card, R.drawable.forward, 22);
        card.setContentDescription(title + ". " + subtitle);
        card.setOnClickListener(listener);
    }

    LinearLayout panel(LinearLayout parent) {
        LinearLayout panel = column(parent, 14);
        panel.setBackground(shape(WHITE, 20));
        pad(panel, 16, 16);
        return panel;
    }

    void pair(LinearLayout parent, String first, OnClickListener left, String second, OnClickListener right) {
        weight(button(parent, first, PAPER, BLUE, left));
        TextView end = button(parent, second, PAPER, BLUE, right);
        weight(end);
        ((LayoutParams) end.getLayoutParams()).leftMargin = dp(8);
    }

    LinearLayout row(LinearLayout parent, int margin) {
        LinearLayout row = column(parent, margin);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private LinearLayout column(LinearLayout parent, int margin) {
        LinearLayout group = new LinearLayout(getContext());
        group.setOrientation(VERTICAL);
        parent.addView(group, MATCH_PARENT, WRAP_CONTENT);
        top(group, margin);
        return group;
    }

    private ImageView icon(LinearLayout parent, int resource, int size) {
        ImageView image = new ImageView(getContext());
        image.setImageResource(resource);
        parent.addView(image, dp(size), dp(size));
        return image;
    }

    TextView text(LinearLayout parent, String title, int size, int color, boolean bold) {
        TextView view = new TextView(getContext());
        view.setText(title);
        view.setTextColor(color);
        view.setTextSize(size);
        view.setTypeface(android.graphics.Typeface.create(bold ? "sans-serif-medium" : "sans-serif", android.graphics.Typeface.NORMAL));
        view.setIncludeFontPadding(false);
        parent.addView(view, parent.getOrientation() == HORIZONTAL ? WRAP_CONTENT : MATCH_PARENT, WRAP_CONTENT);
        return view;
    }

    TextView button(LinearLayout parent, String title, int bg, int fg, OnClickListener listener) {
        TextView view = new androidx.appcompat.widget.AppCompatButton(getContext());
        view.setAllCaps(false);
        view.setText(title);
        view.setTextColor(fg);
        view.setTextSize(16);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(48));
        view.setMinWidth(0);
        view.setStateListAnimator(null);
        view.setBackgroundTintList(null);
        touch(view, bg);
        pad(view, 12, 10);
        view.setOnClickListener(listener);
        parent.addView(view, parent.getOrientation() == HORIZONTAL ? WRAP_CONTENT : MATCH_PARENT, WRAP_CONTENT);
        return view;
    }

    private void touch(View view, int color) {
        view.setFocusable(true);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40829aff), shape(color, 16), null));
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private void weight(View view) {
        view.setLayoutParams(new LayoutParams(0, WRAP_CONTENT, 1));
    }

    void top(View view, int margin) { ((LayoutParams) view.getLayoutParams()).topMargin = dp(margin); }
    void pad(View view, int x, int y) { view.setPadding(dp(x), dp(y), dp(x), dp(y)); }
    int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
