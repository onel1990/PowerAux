package com.tirex.poweraux;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements AudioService.Listener {

    private static final int REQ_PERM = 11;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;

    // Spotify-style Now Playing palette (independent of the app theme)
    private static final int SP_BG = 0xFF121212;
    private static final int SP_GREEN = 0xFF1DB954;
    private static final int SP_TEXT = 0xFFFFFFFF;
    private static final int SP_SUB = 0xFFB3B3B3;
    private static final int SP_TRACK = 0x59FFFFFF;
    private static final int SP_RIPPLE = 0x33FFFFFF;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private Prefs prefs;
    private boolean dark;
    private Theme.Scheme cs;

    private FrameLayout root;
    private FrameLayout content;
    private View libraryView;
    private View playerView;
    private View settingsView;

    // now-playing backdrop: blurred album art + scrim behind the content layer
    private ImageView playerBg;
    private View playerContent;

    // library
    private static final int TAB_ARTISTS = 0;
    private static final int TAB_ALBUMS = 1;
    private static final int TAB_SONGS = 2;
    private ListView songsList;
    private ListView albumsList;
    private ListView artistsList;
    private SongAdapter songAdapter;
    private AlbumAdapter albumAdapter;
    private ArtistAdapter artistAdapter;
    private Ui.Segmented tabsSeg;
    private int tab = TAB_SONGS;
    private LinearLayout emptyView;
    private TextView emptyTitle;
    private TextView emptySub;
    private Ui.Chip emptyAction;
    private FrameLayout miniWrap;
    private FrameLayout miniCard;
    private ImageView miniArt;
    private TextView miniTitle;
    private TextView miniSub;
    private Ui.IconView miniPlay;
    private Dash.MiniRuler miniRuler;
    private Drawable phList;
    private Drawable phMini;
    private Drawable phBig;

    // player
    private FrameLayout artWrap;
    private ImageView playerArt;
    private TextView pTitle;
    private TextView pSub;
    private Dash.SeekGauge pSlider;
    private Dash.GaugePlay btnPlay;
    private Dash.DialButton btnNext;
    private Dash.DialButton btnPrev;
    private Dash.DialButton btnShuffle;
    private Dash.DialButton btnRepeat;
    private Dash.DialButton heartBtn;
    private boolean playerOpen = false;
    private boolean restorePlayer = false;
    private boolean sliderDragging = false;

    // settings
    private Ui.Segmented modeSeg;
    private Ui.Chip wallChip;
    private View[] seedDots;
    private Ui.M3Switch swCf;
    private Ui.M3Switch sw432;
    private Ui.M3Switch swHra;
    private boolean hraSupported;
    private Ui.M3Slider cfSlider;
    private TextView cfValue;
    private boolean settingsOpen = false;

    // data
    private final List<Library.Song> songs = new ArrayList<>();
    private final List<Library.Album> albums = new ArrayList<>();
    private final List<Library.Artist> artists = new ArrayList<>();
    private boolean scanned = false;
    private AudioService svc;
    private boolean resumed = false;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    // ------------------------------------------------------------------
    // lifecycle
    // ------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);

        int mode = prefs.themeMode();
        dark = mode == 2 || (mode == 0 && Theme.systemIsDark(this));
        int seed = prefs.themeSeed();
        if (seed == -1) seed = Theme.wallpaperSeed(this);
        cs = Theme.build(seed, dark);

        buildUi();
        setupWindow();
        registerBackCallback();
        startService(new Intent(this, AudioService.class));

        if (hasPermission()) scanLibrary();
        else showNeedPermission();

        if (savedInstanceState != null) {
            if (savedInstanceState.getBoolean("settings_open", false)) openSettings(false);
            if (savedInstanceState.getBoolean("player_open", false)) restorePlayer = true;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("settings_open", settingsOpen);
        outState.putBoolean("player_open", playerOpen || restorePlayer);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        svc = AudioService.get();
        if (svc != null) svc.setListener(this);
        else ui.postDelayed(bindRetry, 120);
        if (hasPermission() && !scanned) scanLibrary();
        if (hasPermission()) updateEmpty();
        updateMini();
        updatePlayer();
        tryRestorePlayer();
        ui.removeCallbacks(tick);
        ui.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        if (svc != null) svc.setListener(null);
        ui.removeCallbacks(tick);
        ui.removeCallbacks(bindRetry);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        bg.shutdownNow();
        ui.removeCallbacksAndMessages(null);
    }

    @Override
    public void onBackPressed() {
        if (handleBack()) return;
        super.onBackPressed();
    }

    /**
     * Closes the topmost in-app screen; false when back should leave the app.
     * Target 36 enables predictive back, so the system back gesture/button goes
     * through OnBackInvokedCallback instead of onBackPressed.
     */
    private boolean handleBack() {
        if (settingsOpen) {
            closeSettings();
            return true;
        }
        if (playerOpen) {
            closePlayer(true);
            return true;
        }
        return false;
    }

    private void registerBackCallback() {
        if (Build.VERSION.SDK_INT < 33) return;
        OnBackInvokedCallback cb = new OnBackInvokedCallback() {
            @Override
            public void onBackInvoked() {
                if (!handleBack()) finish();
            }
        };
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
    }

    @Override
    public void onServiceUpdate() {
        updateMini();
        updatePlayer();
        tryRestorePlayer();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_PERM) return;
        if (hasPermission()) {
            scanLibrary();
        } else {
            showNeedPermission();
        }
    }

    // ------------------------------------------------------------------
    // window
    // ------------------------------------------------------------------

    private void setupWindow() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setStatusBarColor(Color.TRANSPARENT);
            w.setNavigationBarColor(Color.TRANSPARENT);
            w.setNavigationBarContrastEnforced(false);
            w.setDecorFitsSystemWindows(false);
        } else {
            w.setStatusBarColor(cs.surface);
            w.setNavigationBarColor(cs.surface);
        }
        refreshSystemBars();
    }

    /**
     * Status/nav icon colour: dark icons on the light app theme, light icons on the
     * dark app theme, and always light icons while the (always dark) Spotify-style
     * Now Playing screen is on top.
     */
    private void refreshSystemBars() {
        boolean darkIcons = !dark && !playerOpen;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController ic = getWindow().getDecorView().getWindowInsetsController();
            if (ic == null) return;
            int flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            ic.setSystemBarsAppearance(darkIcons ? flags : 0, flags);
        } else {
            int flags = 0;
            if (darkIcons) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 27) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }
    }

    // ------------------------------------------------------------------
    // ui assembly
    // ------------------------------------------------------------------

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackground(new Panel.BackdropDrawable(cs, this));
        content = new FrameLayout(this);
        content.setBackgroundColor(Color.TRANSPARENT);
        root.addView(content, new FrameLayout.LayoutParams(MATCH, MATCH));

        phList = new Ui.ArtPlaceholder(cs.plateMid, cs.tickOffMajor, Ui.dp(this, 10));
        phMini = new Ui.ArtPlaceholder(cs.plateMid, cs.tickOffMajor, Ui.dp(this, 10));
        phBig = new Ui.ArtPlaceholder(cs.plateTop, cs.tickOffMajor, Ui.dp(this, 20));

        libraryView = buildLibrary();
        playerView = buildPlayer();
        settingsView = buildSettings();
        settingsView.setBackground(new Panel.BackdropDrawable(cs, this));

        content.addView(libraryView, new FrameLayout.LayoutParams(MATCH, MATCH));
        content.addView(playerView, new FrameLayout.LayoutParams(MATCH, MATCH));
        content.addView(settingsView, new FrameLayout.LayoutParams(MATCH, MATCH));
        playerView.setVisibility(View.GONE);
        settingsView.setVisibility(View.GONE);

        // Insets go on each screen, not on the shared content frame: every screen's
        // background (mesh backdrop, player/settings scrim) must run edge-to-edge
        // under the status and navigation bars, while its content stays clear.
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                    android.graphics.Insets i = in.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    libraryView.setPadding(i.left, i.top, i.right, i.bottom);
                    playerContent.setPadding(i.left, i.top, i.right, i.bottom);
                    settingsView.setPadding(i.left, i.top, i.right, i.bottom);
                    return in;
                }
            });
            root.requestApplyInsets();
        }
        setContentView(root);
    }

    private LinearLayout buildLibrary() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setBackgroundColor(Color.TRANSPARENT);

        // header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dpi(this, 24), Ui.dpi(this, 14), Ui.dpi(this, 16), Ui.dpi(this, 4));
        TextView title = Ui.text(this, "PowerAux", 30, cs.onSurface, true);
        title.setLetterSpacing(-0.02f);
        header.addView(title, new LinearLayout.LayoutParams(0, WRAP, 1f));
        header.addView(Ui.iconButton(this, cs, Icon.TUNE, cs.onSurface, cs.ripple, 22, 44,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View x) {
                        openSettings(true);
                    }
                }));
        v.addView(header);

        // tabs — instrument-cluster segmented control
        tabsSeg = new Ui.Segmented(this, cs, new String[]{"Artists", "Albums", "Songs"});
        tabsSeg.setSelected(2, false);
        tabsSeg.setOnSelect(new Ui.Segmented.OnSelect() {
            @Override
            public void onSelect(int index) {
                tab = index == 0 ? TAB_ARTISTS : (index == 1 ? TAB_ALBUMS : TAB_SONGS);
                applyTab();
            }
        });
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        segLp.setMargins(Ui.dpi(this, 20), Ui.dpi(this, 10), Ui.dpi(this, 20), Ui.dpi(this, 10));
        v.addView(tabsSeg, segLp);

        // list area
        FrameLayout area = new FrameLayout(this);
        v.addView(area, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        songsList = new ListView(this);
        songsList.setDivider(null);
        songsList.setDividerHeight(0);
        songsList.setSelector(new ColorDrawable(Color.TRANSPARENT));
        songsList.setCacheColorHint(Color.TRANSPARENT);
        songsList.setClipToPadding(false);
        songsList.setPadding(0, 0, 0, Ui.dpi(this, 4));
        songAdapter = new SongAdapter();
        songsList.setAdapter(songAdapter);
        songsList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> p, View view, int pos, long id) {
                AudioService s = s();
                if (s == null || pos < 0 || pos >= songs.size()) return;
                s.playQueue(songs, pos);
                updateMini();
                updatePlayer();
            }
        });
        area.addView(songsList, new FrameLayout.LayoutParams(MATCH, MATCH));

        albumsList = new ListView(this);
        albumsList.setDivider(null);
        albumsList.setDividerHeight(0);
        albumsList.setSelector(new ColorDrawable(Color.TRANSPARENT));
        albumsList.setCacheColorHint(Color.TRANSPARENT);
        albumsList.setClipToPadding(false);
        albumsList.setPadding(0, 0, 0, Ui.dpi(this, 4));
        albumAdapter = new AlbumAdapter();
        albumsList.setAdapter(albumAdapter);
        albumsList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> p, View view, int pos, long id) {
                AudioService s = s();
                if (s == null || pos < 0 || pos >= albums.size()) return;
                Library.Album a = albums.get(pos);
                s.playQueue(a.songs, 0);
                updateMini();
                updatePlayer();
                if (s.current() != null) openPlayer(true);
            }
        });
        albumsList.setVisibility(View.GONE);
        area.addView(albumsList, new FrameLayout.LayoutParams(MATCH, MATCH));

        artistsList = new ListView(this);
        artistsList.setDivider(null);
        artistsList.setDividerHeight(0);
        artistsList.setSelector(new ColorDrawable(Color.TRANSPARENT));
        artistsList.setCacheColorHint(Color.TRANSPARENT);
        artistsList.setClipToPadding(false);
        artistsList.setPadding(0, 0, 0, Ui.dpi(this, 4));
        artistAdapter = new ArtistAdapter();
        artistsList.setAdapter(artistAdapter);
        artistsList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> p, View view, int pos, long id) {
                AudioService s = s();
                if (s == null || pos < 0 || pos >= artists.size()) return;
                Library.Artist a = artists.get(pos);
                s.playQueue(a.songs, 0);
                updateMini();
                updatePlayer();
                if (s.current() != null) openPlayer(true);
            }
        });
        artistsList.setVisibility(View.GONE);
        area.addView(artistsList, new FrameLayout.LayoutParams(MATCH, MATCH));

        // empty / permission state
        emptyView = new LinearLayout(this);
        emptyView.setOrientation(LinearLayout.VERTICAL);
        emptyView.setGravity(Gravity.CENTER_HORIZONTAL);
        emptyView.setPadding(Ui.dpi(this, 32), 0, Ui.dpi(this, 32), 0);
        Ui.IconView note = new Ui.IconView(this, Icon.NOTE, cs.outline);
        note.setGlyphPx(Ui.dpi(this, 56));
        emptyView.addView(note, new LinearLayout.LayoutParams(Ui.dpi(this, 56), Ui.dpi(this, 56)));
        emptyTitle = Ui.text(this, "", 18, cs.onSurface, true);
        emptyTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams etlp = new LinearLayout.LayoutParams(WRAP, WRAP);
        etlp.topMargin = Ui.dpi(this, 14);
        emptyView.addView(emptyTitle, etlp);
        emptySub = Ui.text(this, "", 14, cs.onSurfaceVariant, false);
        emptySub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams eslp = new LinearLayout.LayoutParams(WRAP, WRAP);
        eslp.topMargin = Ui.dpi(this, 6);
        emptyView.addView(emptySub, eslp);
        emptyAction = new Ui.Chip(this, cs, "Allow access");
        LinearLayout.LayoutParams ealp = new LinearLayout.LayoutParams(WRAP, WRAP);
        ealp.topMargin = Ui.dpi(this, 16);
        emptyView.addView(emptyAction, ealp);
        emptyAction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                onEmptyAction();
            }
        });
        emptyView.setVisibility(View.GONE);
        area.addView(emptyView, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));

        // mini player — instrument strip: plate card with a ticked progress ruler
        miniWrap = new FrameLayout(this);
        miniWrap.setPadding(Ui.dpi(this, 14), Ui.dpi(this, 2), Ui.dpi(this, 14), Ui.dpi(this, 12));
        miniCard = new FrameLayout(this);
        miniCard.setBackground(Panel.clickable(this, cs, 18f, cs.ripple));
        Ui.clipRounded(miniCard, Ui.dp(this, 18));
        miniCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                openPlayer(true);
            }
        });

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dpi(this, 10), Ui.dpi(this, 8), Ui.dpi(this, 8), Ui.dpi(this, 20));
        miniArt = new ImageView(this);
        miniArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Ui.clipRounded(miniArt, Ui.dp(this, 12));
        row.addView(miniArt, new LinearLayout.LayoutParams(Ui.dpi(this, 46), Ui.dpi(this, 46)));
        LinearLayout mt = new LinearLayout(this);
        mt.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mtlp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        mtlp.setMargins(Ui.dpi(this, 12), 0, Ui.dpi(this, 8), 0);
        miniTitle = Ui.text(this, "", 15, cs.onSurface, true);
        miniTitle.setSingleLine(true);
        miniTitle.setEllipsize(TextUtils.TruncateAt.END);
        miniSub = Ui.text(this, "", 12.5f, cs.onSurfaceVariant, false);
        miniSub.setSingleLine(true);
        miniSub.setEllipsize(TextUtils.TruncateAt.END);
        mt.addView(miniTitle);
        mt.addView(miniSub);
        row.addView(mt, mtlp);
        miniPlay = Ui.iconButton(this, cs, Icon.PLAY, cs.onSurface, cs.ripple, 22, 42,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View x) {
                        AudioService s = s();
                        if (s != null) s.togglePlay();
                    }
                });
        row.addView(miniPlay);
        miniCard.addView(row, new FrameLayout.LayoutParams(MATCH, Ui.dpi(this, 68)));
        miniRuler = new Dash.MiniRuler(this);
        FrameLayout.LayoutParams bplp = new FrameLayout.LayoutParams(MATCH, Ui.dpi(this, 14));
        bplp.gravity = Gravity.BOTTOM;
        bplp.bottomMargin = Ui.dpi(this, 1);
        miniCard.addView(miniRuler, bplp);
        miniWrap.addView(miniCard, new FrameLayout.LayoutParams(MATCH, WRAP));
        miniWrap.setVisibility(View.GONE);
        v.addView(miniWrap);
        return v;
    }

    private LinearLayout.LayoutParams ctrlLp(int wDp) {
        return new LinearLayout.LayoutParams(Ui.dpi(this, wDp), Ui.dpi(this, wDp));
    }

    /** Elastic space between transport buttons: equal weight keeps the row symmetric at any width. */
    private LinearLayout.LayoutParams ctrlGap() {
        return new LinearLayout.LayoutParams(0, 1, 1f);
    }

    /** Equal-width slot that centres one button — used for the player's utility row. */
    private View utilSlot(View child) {
        FrameLayout box = new FrameLayout(this);
        box.addView(child, new FrameLayout.LayoutParams(Ui.dpi(this, 44), Ui.dpi(this, 44), Gravity.CENTER));
        box.setLayoutParams(new LinearLayout.LayoutParams(0, WRAP, 1f));
        return box;
    }

    /** Small instrument dial with a coloured glyph (shuffle / repeat / heart / footer icons). */
    private Dash.DialButton dial(int kind, int color, View.OnClickListener click) {
        Dash.DialButton b = new Dash.DialButton(this, kind);
        b.setColor(color);
        b.setOnClickListener(click);
        return b;
    }

    // ------------------------------------------------------------------
    // player sheets (overflow / up next / audio effects)
    // ------------------------------------------------------------------

    private void showPlayerMenu() {
        new android.app.AlertDialog.Builder(this)
                .setItems(new String[]{"Up next", "Audio effects", "Stop playback"},
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                if (which == 0) showQueueDialog();
                                else if (which == 1) showFxDialog();
                                else {
                                    AudioService s = s();
                                    if (s != null) s.stopPlayback();
                                    closePlayer(true);
                                }
                            }
                        })
                .show();
    }

    private void showQueueDialog() {
        final AudioService s = s();
        if (s == null) return;
        final List<Library.Song> queue = s.queueInOrder();
        if (queue.isEmpty()) return;
        int cur = s.queuePos();
        String[] items = new String[queue.size()];
        for (int i = 0; i < queue.size(); i++) {
            Library.Song t = queue.get(i);
            items[i] = (i == cur ? "\u25B6  " : "     ") + t.title + " \u2014 " + t.displayArtist();
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("Up next")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        s.jumpToQueuePos(which);
                        updatePlayer();
                        updateMini();
                    }
                })
                .show();
    }

    private void showFxDialog() {
        final AudioService s = s();
        if (s == null) return;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dpi(this, 24), Ui.dpi(this, 12), Ui.dpi(this, 24), Ui.dpi(this, 4));

        // Volume lives here now that the Now Playing screen is Spotify-style (no volume row there).
        LinearLayout volBox = new LinearLayout(this);
        volBox.setOrientation(LinearLayout.VERTICAL);
        volBox.addView(Ui.text(this, "Volume", 16, cs.onSurface, false));
        Ui.M3Slider vol = new Ui.M3Slider(this, cs.led, cs.tickOff, cs.needle);
        vol.setProgress(prefs.volume());
        vol.setOnChange(new Ui.M3Slider.OnChange() {
            @Override
            public void onChange(float p, boolean fromUser) {
                if (!fromUser) return;
                AudioService svc = s();
                if (svc != null) svc.setVolume(p);
            }
        });
        LinearLayout.LayoutParams vblp = new LinearLayout.LayoutParams(MATCH, WRAP);
        vblp.bottomMargin = Ui.dpi(this, 8);
        volBox.addView(vol, new LinearLayout.LayoutParams(MATCH, WRAP));
        box.addView(volBox, vblp);

        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.setGravity(Gravity.CENTER_VERTICAL);
        r1.addView(Ui.text(this, "Crossfeed", 16, cs.onSurface, false),
                new LinearLayout.LayoutParams(0, WRAP, 1f));
        Ui.M3Switch sw1 = new Ui.M3Switch(this, cs);
        sw1.setChecked(s.crossfeed());
        sw1.setOnChecked(new Ui.M3Switch.OnChecked() {
            @Override
            public void onChecked(boolean checked) {
                AudioService svc = s();
                if (svc != null) svc.setCrossfeed(checked, svc.crossfeedAmount());
            }
        });
        r1.addView(sw1);
        box.addView(r1, new LinearLayout.LayoutParams(MATCH, Ui.dpi(this, 52)));

        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.setGravity(Gravity.CENTER_VERTICAL);
        r2.addView(Ui.text(this, "432 Hz tuning", 16, cs.onSurface, false),
                new LinearLayout.LayoutParams(0, WRAP, 1f));
        Ui.M3Switch sw2 = new Ui.M3Switch(this, cs);
        sw2.setChecked(s.tune432());
        sw2.setOnChecked(new Ui.M3Switch.OnChecked() {
            @Override
            public void onChecked(boolean checked) {
                AudioService svc = s();
                if (svc != null) svc.setTuning432(checked);
            }
        });
        r2.addView(sw2);
        box.addView(r2, new LinearLayout.LayoutParams(MATCH, Ui.dpi(this, 52)));

        new android.app.AlertDialog.Builder(this)
                .setTitle("Audio effects")
                .setView(box)
                .setPositiveButton("Done", null)
                .show();
    }

    private View buildPlayer() {
        // Spotify-style Now Playing. It owns its own dark palette (near-black base,
        // white type, #1DB954 accent) whatever the app theme is, and the album art is
        // stretched full-bleed behind a dark gradient scrim as a blurred colour wash.
        final FrameLayout rootP = new FrameLayout(this);
        rootP.setBackgroundColor(SP_BG);

        playerBg = new ImageView(this);
        playerBg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        rootP.addView(playerBg, new FrameLayout.LayoutParams(MATCH, MATCH));

        View scrim = new View(this);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x99000000, 0xD9000000, 0xFF000000}));
        rootP.addView(scrim, new FrameLayout.LayoutParams(MATCH, MATCH));

        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setBackgroundColor(Color.TRANSPARENT);
        playerContent = v;

        // ---- top bar: collapse chevron, label, overflow (Spotify header)
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dpi(this, 12), Ui.dpi(this, 10), Ui.dpi(this, 12), Ui.dpi(this, 4));
        top.addView(Ui.iconButton(this, null, Icon.DOWN, SP_TEXT, SP_RIPPLE, 26, 44,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View x) {
                        closePlayer(true);
                    }
                }));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView np = Ui.label(this, "NOW PLAYING", 11, SP_SUB);
        top.addView(np);
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        top.addView(Ui.iconButton(this, null, Icon.MORE, SP_TEXT, SP_RIPPLE, 22, 44,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View x) {
                        showPlayerMenu();
                    }
                }));
        v.addView(top);

        // ---- artwork: square album cover, rounded, soft shadow
        artWrap = new FrameLayout(this);
        artWrap.setPadding(Ui.dpi(this, 24), Ui.dpi(this, 6), Ui.dpi(this, 24), Ui.dpi(this, 16));
        v.addView(artWrap, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        playerArt = new Ui.RoundedImageView(this, Ui.dp(this, 12));
        Ui.lift(playerArt, this, 12, 12f);
        artWrap.addView(playerArt, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));
        artWrap.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View vw, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                int availW = r - l - artWrap.getPaddingLeft() - artWrap.getPaddingRight();
                int availH = b - t - artWrap.getPaddingTop() - artWrap.getPaddingBottom();
                int sz = Math.max(0, Math.min(availW, availH));
                ViewGroup.LayoutParams lp = playerArt.getLayoutParams();
                if (lp.width != sz || lp.height != sz) {
                    lp.width = sz;
                    lp.height = sz;
                    playerArt.setLayoutParams(lp);
                }
            }
        });

        // ---- track info: title + artist left, like button right
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setPadding(Ui.dpi(this, 24), 0, Ui.dpi(this, 12), 0);
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        pTitle = Ui.text(this, "", 24, SP_TEXT, true);
        pTitle.setSingleLine(true);
        pTitle.setEllipsize(TextUtils.TruncateAt.END);
        pSub = Ui.text(this, "", 15, SP_SUB, false);
        pSub.setSingleLine(true);
        pSub.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(pTitle, new LinearLayout.LayoutParams(MATCH, WRAP));
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        subLp.topMargin = Ui.dpi(this, 3);
        titleCol.addView(pSub, subLp);
        titleRow.addView(titleCol, new LinearLayout.LayoutParams(0, WRAP, 1f));
        heartBtn = dial(Icon.HEART, SP_SUB, new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                AudioService s = s();
                Library.Song cur = s == null ? null : s.current();
                if (cur == null) return;
                prefs.setFavorite(cur.id, !prefs.isFavorite(cur.id));
                updatePlayer();
            }
        });
        titleRow.addView(heartBtn, new LinearLayout.LayoutParams(Ui.dpi(this, 44), Ui.dpi(this, 44)));
        v.addView(titleRow);

        // ---- scrubber: odometer-style seek gauge (ticked scale, needle, rolling digits)
        LinearLayout sl = new LinearLayout(this);
        sl.setOrientation(LinearLayout.VERTICAL);
        sl.setPadding(Ui.dpi(this, 12), Ui.dpi(this, 8), Ui.dpi(this, 12), 0);
        pSlider = new Dash.SeekGauge(this);
        pSlider.setOnChange(new Dash.SeekGauge.OnChange() {
            @Override
            public void onChange(float p, boolean fromUser) {
                if (!fromUser) return;
                sliderDragging = true;
                AudioService s = s();
                long d = s == null ? 0 : s.durationMs();
                pSlider.setTimes((long) (p * d), d);
            }
        });
        sl.addView(pSlider, new LinearLayout.LayoutParams(MATCH, WRAP));
        v.addView(sl);

        // ---- transport: shuffle, previous dial, play speedometer, next dial, repeat
        LinearLayout ctrl = new LinearLayout(this);
        ctrl.setOrientation(LinearLayout.HORIZONTAL);
        ctrl.setGravity(Gravity.CENTER);
        ctrl.setPadding(Ui.dpi(this, 8), Ui.dpi(this, 6), Ui.dpi(this, 8), Ui.dpi(this, 4));
        btnShuffle = dial(Icon.SHUFFLE, SP_SUB, new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                AudioService s = s();
                if (s == null) return;
                s.setShuffle(!s.isShuffle());
                updatePlayer();
            }
        });
        ctrl.addView(btnShuffle, ctrlLp(46));
        ctrl.addView(new View(this), ctrlGap());
        btnPrev = new Dash.DialButton(this, Icon.PREV);
        btnPrev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                AudioService s = s();
                if (s != null) s.prev();
            }
        });
        ctrl.addView(btnPrev, ctrlLp(58));
        ctrl.addView(new View(this), ctrlGap());
        btnPlay = new Dash.GaugePlay(this);
        btnPlay.setKind(Icon.PLAY);
        btnPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                AudioService s = s();
                if (s != null) s.togglePlay();
            }
        });
        ctrl.addView(btnPlay, ctrlLp(92));
        ctrl.addView(new View(this), ctrlGap());
        btnNext = new Dash.DialButton(this, Icon.NEXT);
        btnNext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                AudioService s = s();
                if (s != null) s.next();
            }
        });
        ctrl.addView(btnNext, ctrlLp(58));
        ctrl.addView(new View(this), ctrlGap());
        btnRepeat = dial(Icon.REPEAT, SP_SUB, new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                AudioService s = s();
                if (s == null) return;
                s.setRepeat((s.repeatMode() + 1) % 3);
                updatePlayer();
            }
        });
        ctrl.addView(btnRepeat, ctrlLp(46));
        v.addView(ctrl, new LinearLayout.LayoutParams(MATCH, WRAP));

        // ---- bottom row: queue / audio effects / stop (Spotify-style footer icons)
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(Ui.dpi(this, 20), Ui.dpi(this, 2), Ui.dpi(this, 20), Ui.dpi(this, 12));
        bottom.addView(utilSlot(dial(Icon.QUEUE, SP_SUB, new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                showQueueDialog();
            }
        })));
        bottom.addView(utilSlot(dial(Icon.TUNE, SP_SUB, new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                showFxDialog();
            }
        })));
        bottom.addView(utilSlot(dial(Icon.STOP, SP_SUB, new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                AudioService s = s();
                if (s != null) s.stopPlayback();
                closePlayer(true);
            }
        })));
        v.addView(bottom, new LinearLayout.LayoutParams(MATCH, WRAP));

        rootP.addView(v, new FrameLayout.LayoutParams(MATCH, MATCH));
        return rootP;
    }

    private LinearLayout settingsCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Panel.surface(this, cs, 16));
        card.setPadding(Ui.dpi(this, 16), Ui.dpi(this, 14), Ui.dpi(this, 16), Ui.dpi(this, 14));
        return card;
    }

    private LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.topMargin = Ui.dpi(this, 14);
        return lp;
    }

    /** Instrument-print card title with a red index tick (APPEARANCE, SOUND, ABOUT). */
    private View cardLabel(String s) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        View tick = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setColor(cs.needle);
        g.setCornerRadius(Ui.dp(this, 1.5f));
        tick.setBackground(g);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(Ui.dpi(this, 3), Ui.dpi(this, 12));
        tlp.rightMargin = Ui.dpi(this, 8);
        row.addView(tick, tlp);
        row.addView(Ui.label(this, s, 11, cs.inkDim));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.bottomMargin = Ui.dpi(this, 10);
        row.setLayoutParams(lp);
        return row;
    }

    private View hairline() {
        View d = new View(this);
        d.setBackgroundColor(cs.plateRimSoft);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, Math.max(1, Ui.dpi(this, 0.7f)));
        lp.topMargin = Ui.dpi(this, 12);
        lp.bottomMargin = Ui.dpi(this, 12);
        d.setLayoutParams(lp);
        return d;
    }

    private View buildSettings() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.TRANSPARENT);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(Ui.dpi(this, 20), Ui.dpi(this, 12), Ui.dpi(this, 20), Ui.dpi(this, 28));
        sv.addView(v, new FrameLayout.LayoutParams(MATCH, WRAP));

        // header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(Ui.iconButton(this, cs, Icon.BACK, cs.onSurface, cs.ripple, 22, 44,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View x) {
                        closeSettings();
                    }
                }));
        TextView title = Ui.text(this, "Settings", 26, cs.onSurface, true);
        title.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(WRAP, WRAP);
        tl.leftMargin = Ui.dpi(this, 8);
        header.addView(title, tl);
        v.addView(header);

        // --- Appearance
        LinearLayout appearance = settingsCard();
        appearance.addView(cardLabel("APPEARANCE"));
        modeSeg = new Ui.Segmented(this, cs, new String[]{"System", "Light", "Dark"});
        modeSeg.setOnSelect(new Ui.Segmented.OnSelect() {
            @Override
            public void onSelect(int index) {
                prefs.setThemeMode(index);
                recreate();
            }
        });
        appearance.addView(modeSeg, new LinearLayout.LayoutParams(MATCH, WRAP));
        v.addView(appearance, cardLp());

        // --- Theme color
        LinearLayout colorCard = settingsCard();
        colorCard.addView(cardLabel("THEME COLOR"));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout colorsRow = new LinearLayout(this);
        colorsRow.setOrientation(LinearLayout.HORIZONTAL);
        colorsRow.setGravity(Gravity.CENTER_VERTICAL);
        colorsRow.setPadding(0, Ui.dpi(this, 2), Ui.dpi(this, 4), Ui.dpi(this, 2));
        wallChip = new Ui.Chip(this, cs, "Wallpaper");
        wallChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                prefs.setThemeSeed(-1);
                recreate();
            }
        });
        colorsRow.addView(wallChip);
        seedDots = new View[Theme.PRESET_SEEDS.length];
        for (int i = 0; i < Theme.PRESET_SEEDS.length; i++) {
            final int seed = Theme.PRESET_SEEDS[i];
            View dot = new View(this);
            dot.setContentDescription(Theme.PRESET_NAMES[i]);
            dot.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View x) {
                    prefs.setThemeSeed(seed);
                    recreate();
                }
            });
            int sz = Ui.dpi(this, 34);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(sz, sz);
            dlp.setMargins(Ui.dpi(this, 12), 0, 0, 0);
            colorsRow.addView(dot, dlp);
            seedDots[i] = dot;
        }
        hs.addView(colorsRow, new FrameLayout.LayoutParams(WRAP, WRAP));
        colorCard.addView(hs);
        v.addView(colorCard, cardLp());

        // --- Sound
        LinearLayout soundCard = settingsCard();
        soundCard.addView(cardLabel("SOUND"));

        LinearLayout cfRow = new LinearLayout(this);
        cfRow.setOrientation(LinearLayout.HORIZONTAL);
        cfRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout cfText = new LinearLayout(this);
        cfText.setOrientation(LinearLayout.VERTICAL);
        cfText.addView(Ui.text(this, "Crossfeed", 16, cs.onSurface, true));
        cfText.addView(Ui.text(this,
                "Blends left and right channels for a speaker-like image over headphones.",
                12.5f, cs.onSurfaceVariant, false));
        LinearLayout.LayoutParams cflp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        cflp.rightMargin = Ui.dpi(this, 12);
        cfRow.addView(cfText, cflp);
        swCf = new Ui.M3Switch(this, cs);
        swCf.setOnChecked(new Ui.M3Switch.OnChecked() {
            @Override
            public void onChecked(boolean checked) {
                prefs.setCrossfeed(checked);
                AudioService s = s();
                if (s != null) s.setCrossfeed(checked, prefs.crossfeedAmount());
            }
        });
        cfRow.addView(swCf);
        soundCard.addView(cfRow);

        LinearLayout cfAmt = new LinearLayout(this);
        cfAmt.setOrientation(LinearLayout.VERTICAL);
        cfSlider = new Ui.M3Slider(this, cs.led, cs.tickOff, cs.needle);
        cfSlider.setOnChange(new Ui.M3Slider.OnChange() {
            @Override
            public void onChange(float p, boolean fromUser) {
                if (!fromUser) return;
                int amt = Math.round(p * 100f);
                cfValue.setText(amt + "%");
                prefs.setCrossfeedAmount(amt);
                AudioService s = s();
                if (s != null && s.crossfeed()) s.setCrossfeed(true, amt);
            }
        });
        LinearLayout.LayoutParams cfslp = new LinearLayout.LayoutParams(MATCH, WRAP);
        cfslp.topMargin = Ui.dpi(this, 6);
        cfAmt.addView(cfSlider, cfslp);
        cfValue = Ui.text(this, "50%", 12, cs.onSurfaceVariant, false);
        cfValue.setGravity(Gravity.END);
        cfAmt.addView(cfValue, new LinearLayout.LayoutParams(MATCH, WRAP));
        soundCard.addView(cfAmt);

        soundCard.addView(hairline());

        LinearLayout tRow = new LinearLayout(this);
        tRow.setOrientation(LinearLayout.HORIZONTAL);
        tRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tText = new LinearLayout(this);
        tText.setOrientation(LinearLayout.VERTICAL);
        tText.addView(Ui.text(this, "432 Hz tuning", 16, cs.onSurface, true));
        tText.addView(Ui.text(this,
                "Retunes A4 from 440 Hz to 432 Hz — 0.32 semitone lower, about 1.8% slower.",
                12.5f, cs.onSurfaceVariant, false));
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        trlp.rightMargin = Ui.dpi(this, 12);
        tRow.addView(tText, trlp);
        sw432 = new Ui.M3Switch(this, cs);
        sw432.setOnChecked(new Ui.M3Switch.OnChecked() {
            @Override
            public void onChecked(boolean checked) {
                prefs.setTune432(checked);
                AudioService s = s();
                if (s != null) s.setTuning432(checked);
            }
        });
        tRow.addView(sw432);
        soundCard.addView(tRow);

        soundCard.addView(hairline());

        // --- HRA engine
        hraSupported = AudioEngine.floatSupported(0);
        LinearLayout hRow = new LinearLayout(this);
        hRow.setOrientation(LinearLayout.HORIZONTAL);
        hRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout hText = new LinearLayout(this);
        hText.setOrientation(LinearLayout.VERTICAL);
        hText.addView(Ui.text(this, "HRA sound engine", 16, cs.onSurface, true));
        hText.addView(Ui.text(this,
                hraSupported
                        ? "32-bit float pipeline at the source sample rate — native 24-bit / 192 kHz playback on supported outputs."
                        : "Not supported by this device's audio output — 16-bit PCM playback only.",
                12.5f, cs.onSurfaceVariant, false));
        LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        hrlp.rightMargin = Ui.dpi(this, 12);
        hRow.addView(hText, hrlp);
        swHra = new Ui.M3Switch(this, cs);
        swHra.setOnChecked(new Ui.M3Switch.OnChecked() {
            @Override
            public void onChecked(boolean checked) {
                prefs.setHra(checked);
                AudioService s = s();
                if (s != null) s.setHra(checked);
            }
        });
        if (!hraSupported) {
            swHra.setEnabled(false);
            swHra.setAlpha(0.4f);
        }
        hRow.addView(swHra);
        soundCard.addView(hRow);
        v.addView(soundCard, cardLp());

        // --- About
        LinearLayout aboutCard = settingsCard();
        aboutCard.addView(cardLabel("ABOUT"));
        aboutCard.addView(Ui.text(this, "PowerAux 1.2", 16, cs.onSurface, true));
        TextView ab = Ui.text(this,
                "Local music player · Odometer dashboard · Crossfeed, 432 Hz tuning and 32-bit float HRA engine in the DSP path.",
                13, cs.onSurfaceVariant, false);
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(MATCH, WRAP);
        ablp.topMargin = Ui.dpi(this, 6);
        ab.setLayoutParams(ablp);
        aboutCard.addView(ab);
        v.addView(aboutCard, cardLp());

        return sv;
    }

    // ------------------------------------------------------------------
    // navigation
    // ------------------------------------------------------------------

    private void applyTab() {
        songsList.setVisibility(tab == TAB_SONGS ? View.VISIBLE : View.GONE);
        albumsList.setVisibility(tab == TAB_ALBUMS ? View.VISIBLE : View.GONE);
        artistsList.setVisibility(tab == TAB_ARTISTS ? View.VISIBLE : View.GONE);
        tabsSeg.setSelected(tab == TAB_ARTISTS ? 0 : (tab == TAB_ALBUMS ? 1 : 2), true);
        updateEmpty();
    }

    private void openSettings(boolean animate) {
        settingsOpen = true;
        refreshSettingsState();
        settingsView.setVisibility(View.VISIBLE);
        if (animate) {
            settingsView.setAlpha(0f);
            settingsView.animate().alpha(1f).setDuration(160).start();
        } else {
            settingsView.setAlpha(1f);
        }
    }

    private void closeSettings() {
        settingsOpen = false;
        settingsView.setVisibility(View.GONE);
    }

    private void refreshSettingsState() {
        modeSeg.setSelected(prefs.themeMode(), false);
        int seed = prefs.themeSeed();
        wallChip.setChecked(seed == -1);
        for (int i = 0; i < seedDots.length; i++) {
            boolean sel = seed == Theme.PRESET_SEEDS[i];
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(Theme.PRESET_SEEDS[i]);
            if (sel) g.setStroke(Ui.dpi(this, 2.5f), cs.led);
            seedDots[i].setBackground(g);
            seedDots[i].setSelected(sel);
        }
        swCf.setChecked(prefs.crossfeed());
        sw432.setChecked(prefs.tune432());
        swHra.setChecked(hraSupported && prefs.hra());
        int amt = prefs.crossfeedAmount();
        cfSlider.setProgress(amt / 100f);
        cfValue.setText(amt + "%");
    }

    private void openPlayer(boolean animate) {
        if (playerOpen) return;
        AudioService s = s();
        if (s == null || s.current() == null) return;
        restorePlayer = false;
        playerOpen = true;
        refreshSystemBars();
        updatePlayer();
        playerView.setVisibility(View.VISIBLE);
        if (animate) {
            int h = playerView.getHeight() > 0 ? playerView.getHeight() : Ui.dpi(this, 640);
            playerView.setTranslationY(h);
            playerView.animate().translationY(0f).setDuration(240)
                    .setInterpolator(new DecelerateInterpolator()).start();
        } else {
            playerView.setTranslationY(0f);
        }
    }

    private void closePlayer(boolean animate) {
        if (!playerOpen) return;
        restorePlayer = false;
        playerOpen = false;
        refreshSystemBars();
        sliderDragging = false;
        if (animate) {
            int h = playerView.getHeight() > 0 ? playerView.getHeight() : Ui.dpi(this, 640);
            playerView.animate().translationY(h).setDuration(200)
                    .setInterpolator(new AccelerateInterpolator())
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator a) {
                            if (!playerOpen) {
                                playerView.setVisibility(View.GONE);
                                playerView.animate().setListener(null);
                            }
                        }
                    }).start();
        } else {
            playerView.setTranslationY(0f);
            playerView.setVisibility(View.GONE);
        }
    }

    private void tryRestorePlayer() {
        if (!restorePlayer) return;
        AudioService s = s();
        if (s != null && s.current() != null) openPlayer(false);
    }

    // ------------------------------------------------------------------
    // service plumbing
    // ------------------------------------------------------------------

    private AudioService s() {
        if (svc == null) {
            svc = AudioService.get();
            if (svc != null && resumed) svc.setListener(this);
        }
        return svc;
    }

    private final Runnable bindRetry = new Runnable() {
        @Override
        public void run() {
            if (!resumed) return;
            svc = AudioService.get();
            if (svc != null) {
                svc.setListener(MainActivity.this);
                updateMini();
                updatePlayer();
                tryRestorePlayer();
            } else {
                ui.postDelayed(this, 150);
            }
        }
    };

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            AudioService s = s();
            if (s != null) {
                long d = s.durationMs();
                if (sliderDragging) {
                    if (playerOpen) {
                        long dragged = (long) (pSlider.getProgress() * d);
                        pSlider.setTimes(dragged, d);
                        btnPlay.setProgress(pSlider.getProgress());
                    }
                    if (!pSlider.isDragging()) {
                        sliderDragging = false;
                        s.seekTo((long) (pSlider.getProgress() * d));
                    }
                } else if (playerOpen && d > 0) {
                    float pr = (float) (s.positionMs() / (double) d);
                    pSlider.setProgress(pr);
                    pSlider.setTimes(s.positionMs(), d);
                    btnPlay.setProgress(pr);
                }
                if (miniWrap.getVisibility() == View.VISIBLE) updateMiniProgress(s);
            }
            ui.postDelayed(this, 250);
        }
    };

    private void updateMini() {
        AudioService s = s();
        Library.Song t = s == null ? null : s.current();
        if (t == null) {
            miniWrap.setVisibility(View.GONE);
            return;
        }
        miniWrap.setVisibility(View.VISIBLE);
        miniTitle.setText(t.title);
        miniSub.setText(t.displayArtist() + " · " + t.displayAlbum());
        miniPlay.setKind(s.isPlaying() ? Icon.PAUSE : Icon.PLAY);
        ArtLoader.bind(miniArt, "a" + t.albumId, t, Ui.dpi(this, 44), phMini);
        updateMiniProgress(s);
    }

    private void updateMiniProgress(AudioService s) {
        long d = s.durationMs();
        float p = d <= 0 ? 0f : (float) (s.positionMs() / (double) d);
        miniRuler.setProgress(Math.max(0f, Math.min(1f, p)));
    }

    private void updatePlayer() {
        AudioService s = s();
        Library.Song t = s == null ? null : s.current();
        if (t == null) {
            if (playerOpen) closePlayer(false);
            return;
        }
        pTitle.setText(t.title);
        pSub.setText(t.displayArtist() + " · " + t.displayAlbum());
        ArtLoader.bind(playerArt, "a" + t.albumId, t, Ui.dpi(this, 320), phBig);
        ArtLoader.bind(playerBg, "bg" + t.albumId, t, 96, null);
        btnPlay.setKind(s.isPlaying() ? Icon.PAUSE : Icon.PLAY);
        btnShuffle.setColor(s.isShuffle() ? SP_GREEN : SP_SUB);
        int rep = s.repeatMode();
        btnRepeat.setKind(rep == 2 ? Icon.REPEAT_ONE : Icon.REPEAT);
        btnRepeat.setColor(rep == 0 ? SP_SUB : SP_GREEN);
        boolean fav = prefs.isFavorite(t.id);
        heartBtn.setKind(fav ? Icon.HEART_FILL : Icon.HEART);
        heartBtn.setColor(fav ? SP_GREEN : SP_SUB);
        long d = s.durationMs() > 0 ? s.durationMs() : t.durationMs;
        long pos = s.positionMs();
        if (!sliderDragging) {
            pSlider.setTimes(pos, d);
            if (d > 0) {
                float pr = (float) (pos / (double) d);
                pSlider.setProgress(pr);
                btnPlay.setProgress(pr);
            }
        }
    }

    // ------------------------------------------------------------------
    // permissions + library
    // ------------------------------------------------------------------

    private boolean hasPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            return checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean canRequestAgain() {
        if (!prefs.permAsked()) return true;
        String p = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
        return shouldShowRequestPermissionRationale(p);
    }

    private void requestMediaPermission() {
        prefs.setPermAsked(true);
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{
                    Manifest.permission.READ_MEDIA_AUDIO,
                    Manifest.permission.POST_NOTIFICATIONS
            }, REQ_PERM);
        } else {
            requestPermissions(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE
            }, REQ_PERM);
        }
    }

    private void openAppSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    private void onEmptyAction() {
        if (hasPermission()) return;
        if (canRequestAgain()) requestMediaPermission();
        else openAppSettings();
    }

    private void showNeedPermission() {
        showEmpty("Music access needed",
                "PowerAux reads your local audio library to play it.",
                canRequestAgain() ? "Allow access" : "Open settings");
    }

    private void showEmpty(String title, String sub, String actionLabel) {
        emptyTitle.setText(title);
        emptySub.setText(sub);
        if (actionLabel != null) {
            emptyAction.setVisibility(View.VISIBLE);
            emptyAction.setText(actionLabel);
            emptyAction.setChecked(false);
        } else {
            emptyAction.setVisibility(View.GONE);
        }
        emptyView.setVisibility(View.VISIBLE);
    }

    private void updateEmpty() {
        if (!hasPermission()) {
            showNeedPermission();
            return;
        }
        if (!scanned) {
            emptyView.setVisibility(View.GONE);
            return;
        }
        if (songs.isEmpty()) {
            showEmpty("No music found",
                    "Add some songs to your device, then reopen PowerAux.", null);
            return;
        }
        emptyView.setVisibility(View.GONE);
    }

    private void scanLibrary() {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                final List<Library.Song> list = Library.scan(getApplicationContext());
                final List<Library.Album> al = Library.albums(list);
                final List<Library.Artist> ar = Library.artists(list);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        songs.clear();
                        songs.addAll(list);
                        albums.clear();
                        albums.addAll(al);
                        artists.clear();
                        artists.addAll(ar);
                        scanned = true;
                        songAdapter.notifyDataSetChanged();
                        albumAdapter.notifyDataSetChanged();
                        artistAdapter.notifyDataSetChanged();
                        updateEmpty();
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------------
    // adapters
    // ------------------------------------------------------------------

    private final class Row extends LinearLayout {
        final ImageView art;
        final TextView title;
        final TextView sub;
        final TextView dur;

        Row(boolean withDuration) {
            super(MainActivity.this);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(Ui.dpi(MainActivity.this, 16), Ui.dpi(MainActivity.this, 8),
                    Ui.dpi(MainActivity.this, 20), Ui.dpi(MainActivity.this, 8));
            setBackgroundColor(Color.TRANSPARENT);
            art = new ImageView(MainActivity.this);
            art.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Ui.clipRounded(art, Ui.dp(MainActivity.this, 9));
            addView(art, new LinearLayout.LayoutParams(
                    Ui.dpi(MainActivity.this, 48), Ui.dpi(MainActivity.this, 48)));
            LinearLayout texts = new LinearLayout(MainActivity.this);
            texts.setOrientation(VERTICAL);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP, 1f);
            tlp.setMargins(Ui.dpi(MainActivity.this, 14), 0, Ui.dpi(MainActivity.this, 10), 0);
            title = Ui.text(MainActivity.this, "", 15, cs.onSurface, true);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            sub = Ui.text(MainActivity.this, "", 12.5f, cs.onSurfaceVariant, false);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(title);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(WRAP, WRAP);
            slp.topMargin = Ui.dpi(MainActivity.this, 2);
            texts.addView(sub, slp);
            addView(texts, tlp);
            dur = Ui.text(MainActivity.this, "", 12, cs.onSurfaceVariant, false);
            dur.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD));
            dur.setVisibility(withDuration ? VISIBLE : GONE);
            addView(dur);
        }
    }

    private final class SongAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return songs.size();
        }

        @Override
        public Object getItem(int p) {
            return songs.get(p);
        }

        @Override
        public long getItemId(int p) {
            return songs.get(p).id;
        }

        @Override
        public View getView(int pos, View cv, ViewGroup parent) {
            Row r;
            if (cv instanceof Row) {
                r = (Row) cv;
            } else {
                r = new Row(true);
            }
            Library.Song s = songs.get(pos);
            AudioService svc = MainActivity.this.s();
            Library.Song cur = svc == null ? null : svc.current();
            boolean isCur = cur != null && cur.id == s.id;
            int main = isCur ? cs.primary : cs.onSurface;
            int dim = isCur ? cs.primary : cs.onSurfaceVariant;
            r.title.setText(s.title);
            r.title.setTextColor(main);
            r.sub.setText(s.displayArtist() + " · " + s.displayAlbum());
            r.sub.setTextColor(dim);
            r.dur.setText(Library.fmtDuration(s.durationMs));
            r.dur.setTextColor(dim);
            ArtLoader.bind(r.art, "a" + s.albumId, s, Ui.dpi(MainActivity.this, 48), phList);
            return r;
        }
    }

    private final class AlbumAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return albums.size();
        }

        @Override
        public Object getItem(int p) {
            return albums.get(p);
        }

        @Override
        public long getItemId(int p) {
            return albums.get(p).id;
        }

        @Override
        public View getView(int pos, View cv, ViewGroup parent) {
            Row r;
            if (cv instanceof Row) {
                r = (Row) cv;
            } else {
                r = new Row(false);
            }
            Library.Album a = albums.get(pos);
            r.title.setText(a.name);
            r.title.setTextColor(cs.onSurface);
            r.sub.setText(a.artist + " · " + a.songs.size() + (a.songs.size() == 1 ? " song" : " songs"));
            r.sub.setTextColor(cs.onSurfaceVariant);
            if (!a.songs.isEmpty()) {
                ArtLoader.bind(r.art, "a" + a.id, a.songs.get(0),
                        Ui.dpi(MainActivity.this, 48), phList);
            }
            return r;
        }
    }

    private final class ArtistAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return artists.size();
        }

        @Override
        public Object getItem(int p) {
            return artists.get(p);
        }

        @Override
        public long getItemId(int p) {
            return p;
        }

        @Override
        public View getView(int pos, View cv, ViewGroup parent) {
            Row r;
            if (cv instanceof Row) {
                r = (Row) cv;
            } else {
                r = new Row(false);
            }
            Library.Artist a = artists.get(pos);
            r.title.setText(a.name);
            r.title.setTextColor(cs.onSurface);
            int n = a.songs.size();
            r.sub.setText(a.albumCount + (a.albumCount == 1 ? " album" : " albums")
                    + " · " + n + (n == 1 ? " song" : " songs"));
            r.sub.setTextColor(cs.onSurfaceVariant);
            if (!a.songs.isEmpty()) {
                Library.Song first = a.songs.get(0);
                ArtLoader.bind(r.art, "a" + first.albumId, first,
                        Ui.dpi(MainActivity.this, 48), phList);
            }
            return r;
        }
    }
}
