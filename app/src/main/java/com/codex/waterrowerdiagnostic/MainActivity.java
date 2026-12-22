package com.codex.waterrowerdiagnostic;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.bluetooth.BluetoothAdapter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Typeface;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.net.DhcpInfo;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity
        implements CoastFlightGame.Host, SpaceGame.Host, ScenePage.Host, HandleSensor.Listener, HeartRateSensor.Listener {
    private static final String ACTION_USB_PERMISSION =
            "com.codex.waterrowerdiagnostic.USB_PERMISSION";
    private static final String APP_NAME = "WAKE";
    private static final String PREFS_NAME = "diagnostic-settings";
    private static final String PREF_SERVER_URL = "server-url";
    private static final String PREF_STREAM = "stream-to-laptop";
    /**
     * Up to 3.28 the Cesium Ion token was cached here for Coast Flight's satellite maps. 3.29 draws
     * its own world and needs no token, so the cached one is deleted at startup and never fetched.
     */
    private static final String PREF_OLD_ION_TOKEN = "cesium-ion-token";
    private static final int DISCOVERY_PORT = 8788;
    private static final String DISCOVERY_REQUEST = "ERGATTA_ROW_DIAG_DISCOVER_V1";
    private static final String DISCOVERY_RESPONSE = "ERGATTA_ROW_DIAG_V1 ";
    /** The S4 needs a breather between commands or it silently drops them. */
    /** Text refresh floor. The gauges animate at display rate regardless of this. */
    private static final long UI_REFRESH_MS = 60;
    private static final int[] COMMAND_GAPS_MS = {60, 100, 150, 250, 400};
    /** Coast drag options, slowest wind-down first. Labelled by feel, not by unit. */
    // Measured by feel on the machine: 0.6 was much too fast, 0.3 still too fast. A real paddle
    // holds its run far longer than a naive drag constant suggests.
    // Lowered a fourth time (0.6 -> 0.3 -> 0.12 -> 0.04) on the rower's word that speed should
    // bleed away slowly. At 3.85 m/s over a 2.4 s stroke gap, 0.12 shed 53% of the speed; 0.04
    // sheds 27%.
    private static final float[] DRAG_OPTIONS = {0.02f, 0.03f, 0.04f, 0.06f, 0.08f, 0.12f};
    private static final String[] DRAG_LABELS = {
            "Longest glide", "Very long glide", "Long glide", "Medium glide", "Short glide",
            "Quick stop"};
    /**
     * Gap between S4 commands. Lower means fresher gauges; too low historically wedged the write
     * path, so it is adjustable from diagnostics and reported with every event.
     */
    private volatile long commandGapMs = 150;
    private volatile float coastDrag = 0.04f;

    /** Swappable content area: home, instruments, or a game. Drawer and scrim sit above it. */
    private FrameLayout screenHost;
    private View homeScreen;
    private View instrumentsScreen;
    private GameView currentGame;
    /** Kept for the life of the app: one WebView, reused, rather than one per entry. */
    private CoastFlightGame coastFlight;
    /** SPACE (3.36 test): the 3D dogfight page. Opened from the drawer until it earns a card. */
    private SpaceGame space;
    private TextView gameClock;
    private GaugeStripView gameStrip;
    /** Local builds only: the camera button over every screen. Null in the published build. */
    private View shotButton;
    private PersonalBests personalBests;
    private final java.util.List<TextView> pbLabels = new java.util.ArrayList<>();

    /* ---------- who is rowing ---------- */

    /**
     * The profile list. Built before {@link #personalBests}, because the records store is whatever
     * file the active profile owns - the first profile keeps the original un-namespaced one, so the
     * rower who has been using this tablet loses nothing.
     */
    private RowerProfiles profiles;
    /** The active profile's row history. Rebound on a switch, never shared between rowers. */
    private SessionLog sessionLog;
    /**
     * The profile whose files are bound right now, so a rename does not read as a switch - and so
     * a row finished during a switch is filed under the rower who actually did it. {@code
     * setActive} has already changed the active profile by the time the listener runs.
     */
    private String boundProfileId;
    /** {@link RowerProfiles} caps the list here; {@code create()} returns the active one when full. */
    private static final int MAX_PROFILES = 12;
    private TextView profileChip;
    /** Built once and reused; the history screen is a single hand-drawn view. */
    private HistoryView historyView;

    /* ---------- session recording ---------- */

    /**
     * The session being recorded, or null between sessions. Up to 3.24 there was no session at
     * all - one row per screen, started when a game opened and committed on the way home - so a
     * half-hour row across four games landed in history as four rows and the strip restarted at
     * every game. Since 3.25.0 the rower begins and ends it: START SESSION or the first stroke
     * begins one, END SESSION closes it, and every screen in between is the same row.
     */
    private SessionLog.Recorder recorder;
    private boolean sessionActive;
    /** Stroke counter at the last tick, to see a stroke land; -1 until the first reading. */
    private int sessionLastStrokeCount = -1;
    /** Set in onCreate: a real launch, not the activity being rebuilt. Every launch starts as the primary rower. */
    private boolean freshLaunch = true;
    /** From a counter at 0, more than this in one read is the counter being read, not rowing. */
    private static final int MAX_STROKES_FROM_ZERO = 3;
    private long sessionLastStrokeMs;
    /** What the next session will be named after: the screen in front when it begins. */
    private String pendingSessionGame = "GAUGES";
    /** Ten minutes with no stroke ends a session on its own, so a forgotten one cannot run for days. */
    private static final long SESSION_IDLE_END_MS = 10 * 60 * 1000L;
    /** The session button on each header that has one; refreshed together. */
    private TextView homeSessionChip;
    private TextView gaugesSessionChip;
    private TextView gameSessionChip;
    /** Automation only: --ei chapter N --ef progress P opens a story game mid-campaign. */
    private int pendingChapter = -1;
    /** Emulator automation: a comic issue to open (--es comic ID, --ei chapter PAGE). */
    private String pendingComic;
    private float pendingProgress;
    private View sessionBanner;
    private TextView sessionBannerText;
    private int sessionBannerSecond = Integer.MIN_VALUE;
    /** The whole second the session buttons last showed; -1 idle. Avoids a string per frame. */
    private int sessionChipSecond = -2;
    /** The title of the screen the recorder is collecting, set by {@link #gameScreen}. */
    private String lastGameTitle = "ROW";
    /** Session-to-date values when the recorder started, so each row counts from zero. */
    private double recorderMetresBase = -1;
    private int recorderStrokesBase = -1;
    private double recorderJoulesBase = -1;
    /** The recorder's own rowing clock: it only advances while strokes are landing. */
    private float recorderSeconds;
    private long recorderTickMs;
    /** Backups are occasional by design - the laptop is usually off and must never be waited on. */
    private static final long BACKUP_MIN_GAP_MS = 5 * 60 * 1000L;
    private long lastBackupMs;

    /**
     * Lifetime metres for the Journey. The monitor's own distance counter accumulates across
     * sessions and can be reset on the S4, so the app tracks its own base and re-bases on a reset.
     */
    private long sessionFirstStrokeMs;
    /** Lifetime + session metres when this session's first stroke landed. */
    private double sessionStartMetres = -1;
    private double sessionWattSum;
    private int sessionWattSamples;
    private TextView lastSessionCard;
    private double journeyLifetime;
    private int journeyBase = -1;
    private double journeySession;
    private int tickCount;
    private static final long RESPONSE_TIMEOUT_MS = 900;
    /** Failures return instantly; a long timeout only stalls the poller before failing anyway. */
    private static final int WRITE_TIMEOUT_MS = 800;
    /**
     * Short enough that the reader releases {@link #ioLock} promptly; a blocking read on the same
     * UsbDeviceConnection is what wedges the OUT endpoint once pulse traffic ramps up.
     */
    private static final int READ_TIMEOUT_MS = 120;
    private static final int WRITE_FAILURES_BEFORE_COOLDOWN = 4;
    private static final long WRITE_COOLDOWN_MS = 1500;
    /** Measured on this unit: cooldowns never clear a wedged pipe, only a reopen does. */
    private static final int WRITE_FAILURES_BEFORE_REOPEN = 10;
    /**
     * Ride through a write blackout instead of reacting to it. Six probes on 3.9.0 showed every
     * host-to-device transfer failing at once - bulk and control alike - with the connection alive
     * and the interface claimed, then working again 0.1-0.7s later. Retrying the same command
     * every 100ms for up to a second outlasts every blackout measured.
     */
    private static final int WRITE_RETRIES = 10;
    private static final long WRITE_RETRY_GAP_MS = 100;
    private static final long WRITE_RETRY_BUDGET_MS = 1000;
    private static final int START_COMMAND_ATTEMPTS = 4;
    /** Stop thrashing the port if reopening is not restoring writes either. */
    private static final int MAX_REOPENS_PER_SESSION = 4;
    /** Let the device settle before reopening; back-to-back reopens just thrash the port. */
    private static final long REOPEN_SETTLE_BASE_MS = 4000;
    private static final int[] BAUD_RATES = {
            1200, 2400, 4800, 9600, 19200, 38400, 57600, 115200
    };

    private UsbManager usbManager;
    private PendingIntent permissionIntent;
    private LinearLayout deviceList;
    private TextView statusView;
    private TextView uploadStatusView;
    private TextView controllerView;
    private TextView handleView;
    private HandleSensor handleSensor;
    private String handleState = "Handle sensor: not started";
    private HeartRateSensor heartSensor;
    private TextView heartView;
    private String heartState = "Heart strap: not started";
    /** From the Bluetooth strap; 0 without one. */
    private int bleHeartRate;
    private static final int PERM_HEART = 4712;
    /** Roll treated as straight ahead; the sensor can be strapped on at any angle. */
    private float handleZeroRoll = Float.NaN;
    private float handleRoll;
    private float steering;
    private static final int PERM_SCAN = 4711;
    /** Full lock at this much roll from neutral. A wrist rolls comfortably about this far. */
    private static final float STEER_FULL_DEG = 35f;
    private static final float STEER_DEADZONE_DEG = 3f;
    /** Latest gamepad state. Steering lives here so no game has to know about Bluetooth. */
    private String controllerName = "";
    private float padX;
    private float padY;
    private String padButton = "";
    private long padLastMs;
    private TextView logView;
    private TextView stateChip;
    private TextView connectionBanner;
    private TextView strokesValue;
    private TextView kcalValue;
    private StrokeShapeView strokeShapeView;
    /* GAUGES extras: rhythm dial, per-stroke power strip, end-of-piece card and a target split. */
    private GaugeRatioDialView ratioDial;
    private GaugePowerStripView powerStrip;
    private GaugeSummaryView pieceSummary;
    /** The coach layer: record watch, negative split, effort bank, warm-up offer, weekly ring. */
    private GaugeCoachView gaugeCoach;
    private TextView paceCaption;
    /** Target split in seconds per 500 m, 0 for none. Tap the PACE tile to set it. */
    private float paceTargetSec;
    private int paceTargetColor;
    /** When the pulse meter last closed a stroke - the catch the best-glide ghost is laid from. */
    private long lastCatchMs;
    private PulseMeter.Stroke lastGaugeStroke;
    private double gaugeWattSum;
    private int gaugeWattSamples;
    /* The piece in progress, for the summary card when it ends. */
    private boolean pieceActive;
    private long pieceStartMs;
    private int pieceStartStrokes;
    private double pieceStartWork;
    private double pieceStartKcal;
    private float pieceStartDistance;
    private int piecePeakWatts;
    private int pieceBestPace;
    private int sessionPeakWatts;
    private TextView workValue;
    private Button diagnosticsToggle;
    private LinearLayout diagnosticsPanel;
    private View diagnosticsScrim;
    private LinearLayout diagnosticsDrawer;
    private int diagnosticsDrawerWidth;
    private volatile boolean diagnosticsOpen;
    private SparklineView sparkline;
    private PaddleView paddleView;
    private GaugeView speedGauge;
    private GaugeView powerGauge;
    private GaugeView rateGauge;
    private BarMeterView powerBar;
    private BarMeterView rateBar;
    private TextView elapsedValue;
    private TextView distanceValue;
    private TextView paceValue;
    private TextView strokeRateValue;
    private TextView wattsValue;
    private TextView s4StatusValue;
    private EditText serverUrlInput;
    private Spinner baudSpinner;

    private final List<UsbDevice> devices = new ArrayList<>();
    private UsbDevice selectedDevice;
    private UsbSerialPort openSerialPort;
    private UsbDeviceConnection openConnection;
    /** Write-path probe: rate-limited, because it holds the I/O lock while it runs. */
    private static final long PROBE_EVERY_MS = 10000;
    // 18 reports gave one identical verdict; three a session is enough to see if it changes.
    private static final int MAX_PROBES_PER_SESSION = 4;
    private static final int PROBE_TIMEOUT_MS = 250;
    private long lastProbeMs;
    private int probesThisSession;
    /** Set once clearing an endpoint halt has been seen to recover a refused write. */
    private volatile boolean clearHaltRecovers;
    private UsbInterface claimedInterface;
    /** CDC data interface (bulk IN/OUT), kept so the claim can be re-taken after a write fails. */
    private UsbInterface dataInterface;
    /** CDC control interface (class 2). The kernel cdc_acm driver binds here, so reclaim it too. */
    private UsbInterface controlInterface;
    /** Rate limit for reclaiming, so a tug-of-war over the interface cannot spin the CPU. */
    private static final long RECLAIM_MIN_GAP_MS = 250;
    private long lastReclaimMs;
    private long lastReclaimReportMs;
    private int reclaimsThisSession;
    /** True once onStop has given the rower back, so onStart knows to take it again. */
    private boolean releasedForBackground;
    private Thread readerThread;
    private Thread protocolWriterThread;
    private Thread statusHeartbeatThread;
    private final AtomicBoolean reading = new AtomicBoolean(false);
    private final AtomicBoolean protocolPolling = new AtomicBoolean(false);
    private final AtomicBoolean statusHeartbeatRunning = new AtomicBoolean(false);
    private final AtomicBoolean discovering = new AtomicBoolean(false);
    /** Serializes reads and writes: this device wedges when both run on the connection at once. */
    private final Object ioLock = new Object();
    private final AtomicBoolean reopenScheduled = new AtomicBoolean(false);
    private final java.util.concurrent.atomic.AtomicInteger reopenCount =
            new java.util.concurrent.atomic.AtomicInteger();
    private final S4Protocol s4Protocol = new S4Protocol(this::handleS4Packet);
    private DemoRower demoRower;
    /** Keeps the agent-link gist current from the tablet (3.30). Holds its own token store. */
    private GistSync gistSync;
    /**
     * The rower's learned range, shared by every game. See RowerProfile.
     *
     * <p>Not final: it belongs to the active profile, so switching rowers replaces it rather than
     * blending one rower's envelope into another's games.
     */
    private RowerProfile profile = new RowerProfile();
    /** Levels, the weekly goal and the streak. Per profile, like the envelope above. */
    private Progress progress = new Progress();
    private HomeProgressView progressView;
    /** STRONGER on the home progress row: typical power now against the rower's first month. */
    private StrengthTileView strengthTile;
    private TextView continueChip;
    private double lastProgressMetres = -1;
    /** Every card's action by title, so CONTINUE can reopen the last game played. */
    private final java.util.HashMap<String, View.OnClickListener> cardActions = new java.util.HashMap<>();
    /** The home grid's animated icons, idled while the game popup covers them. */
    private final java.util.List<GameIconView> homeIcons = new java.util.ArrayList<>();
    /** Each card's looping picture of its game, in reading order (3.29). */
    private final java.util.List<GameFlipbookView> homeFlipbooks = new java.util.ArrayList<>();
    /** NEW LOOK pills by card title, hidden once that card's popup has been opened. */
    private final java.util.HashMap<String, TextView> newLookBadges = new java.util.HashMap<>();
    /** What each card was built with, so its popup can show the same icon, colour and best. */
    private final java.util.HashMap<String, Object[]> cardSpecs = new java.util.HashMap<>();
    /** The open game popup, or null. */
    private GameInfoSheet gameInfoSheet;
    /** Per-stroke power and rate for this run of the app, for Session Art. */
    private final java.util.ArrayList<float[]> sessionStrokes = new java.util.ArrayList<>();
    private PulseMeter.Stroke lastArtStroke;
    private boolean sessionArtShown;

    /* SHUFFLE: random games back to back, one rowing clock across them all. */
    private static final int[] SHUFFLE_MINUTES = {1, 2, 3, 5};
    private int shuffleMinutesIndex = 1;
    private boolean shuffleActive;
    /** True while SHUFFLE itself is changing screens, so showScreen does not end it. */
    private boolean shuffleSwitching;
    private double shuffleAccumSeconds;
    private ShuffleBag shuffleBag;
    private TextView shuffleNextChip;
    /* SHUFFLE decks, score, lock/veto and recap. */
    private static final String[] SHUFFLE_DECKS = {"ALL", "RACES", "CHILL", "SPRINTS", "GAUNTLET"};
    /** Indices into SHUFFLE_TITLES for each deck; ALL is every game. */
    private static final int[][] SHUFFLE_DECK_GAMES = {
            // 3.35: no deck deals the cut cards (ROCKET LAUNCH 5, MEGA PULL 6, CREW BOAT 8, NIGHT GRID 9,
            // TUG OF WAR 11); HEAD RACE 10 stays as RACE's pack mode. Their makers stay so indices hold.
            {0, 1, 2, 3, 4, 7, 10, 12, 13, 14, 15},  // all
            {7, 10, 0, 1},                      // races: RACE, HEAD RACE, ZOMBIE RUN, ROW RUNNER
            {2, 3, 12, 13, 14, 4},              // chill: SKYLINE, WAVE RIDER, COLLECTOR, RIVER, COACH, CANYON
            {15, 1, 0, 4, 7},                   // sprints: FIRE BRIGADE, ROW RUNNER, ZOMBIE RUN, CANYON, RACE
            {15, 1, 0, 4, 7, 10, 3}};           // gauntlet: the sprints plus the pack and the wave, locked at first
    /** The deck a full round unlocks. Locked until then; the index into SHUFFLE_DECKS. */
    private static final int SHUFFLE_LOCKED_DECK = 4;
    /** A beaten boss is worth this per minute of the round, on top of the points scored. */
    private static final int BOSS_BONUS_PER_MINUTE = 150;
    /**
     * Games in a round before the boss. Capped rather than "the whole deck": ALL is fifteen games,
     * which at two minutes each puts the first boss half an hour away, and the boss is meant to be
     * something this session reaches.
     */
    private static final int SHUFFLE_ROUND_GAMES = 5;
    /**
     * The record each shuffle game can break, watched so the recap can say "NEW RECORD" as that
     * game's best moment. Null where the key depends on a setting the shuffle does not pick.
     */
    private static final String[] SHUFFLE_RECORD_KEYS = {
            null, "runner.distance", "city.tallest", "surf.score", "canyon.gates", "rocket.altitude",
            "megapull.peak", null, "crew.sync", "grid.percent", "time.2000", null, "collector.score",
            "river.landmarks", "coach.score", "fire.best"};
    private int shuffleDeck;
    private boolean shuffleLocked;
    private int shuffleCurrent = -1;
    private int shuffleScore;
    private int shuffleStreak;
    private int shuffleLastStrokes = -1;
    private double shuffleWattSum;
    private int shuffleWattSamples;
    private final java.util.ArrayList<ShuffleRecapView.Leg> shuffleLegs = new java.util.ArrayList<>();
    private ShuffleRecapView.Leg shuffleLeg;
    private ShuffleOverlayView shuffleOverlay;
    private TextView shuffleScoreChip;
    private boolean shuffleRecapPending;
    /* SHUFFLE rounds: the boss at the end of one, the wildcards, the carried combo and mystery. */
    /** Games dealt so far in this round, not counting the boss. */
    private int shuffleDealtThisRound;
    /** How many games a full round is - the pool size when the round was dealt. */
    private int shuffleRoundSize;
    private int shuffleRoundNumber = 1;
    private int shuffleRoundsDone;
    private boolean shuffleBossRound;
    private boolean shuffleBossBeaten;
    private int shuffleBossesBeaten;
    private int shuffleBossHp;
    private int shuffleBossMaxHp;
    /** One of ShuffleOverlayView.WILD_*, rolled per game. */
    private int shuffleWildcard;
    private int shuffleRateCap;
    /** Strokes this game that broke the rate cap, so the recap can say what it cost. */
    private long shuffleLastStrokeMs;
    private boolean shuffleMystery;
    private TextView shuffleDeckChip;
    /** The live game and its screen, kept so a look at the gauges can come back to it unharmed. */
    private GameView shuffleGameView;
    private View shuffleGameScreen;
    private String shuffleGameTitle;
    private TextView shuffleReturnChip;
    /** Latest status on the UI thread, for once-a-second sampling. */
    private S4Protocol.Status lastStatus;
    // Bounded so a slow or absent laptop drops old telemetry instead of growing without limit.
    private final BlockingQueue<String> uploadQueue = new ArrayBlockingQueue<>(256);
    private final AtomicBoolean uploading = new AtomicBoolean(false);
    private Thread uploadThread;
    private int selectedBaud = 19200;
    private volatile String serverUrl = "";
    private volatile String lastS4Command = "";
    private volatile boolean autoUpload = false;
    private CheckBox streamCheckBox;
    private TextView streamToggle;
    private volatile long lastRowingStatusUploadMs;
    private volatile long lastRawUploadMs;
    private volatile long droppedUploads;
    private volatile long lastUiUpdateMs;
    private volatile int lastUiStrokes;
    private volatile boolean writePathStalled;
    /** Metric tiles ease toward their readings instead of jumping when a poll lands. */
    private final Handler uiTicker = new Handler(Looper.getMainLooper());
    /** Self-updates from the laptop (3.32). */
    private AppUpdater updater;
    /** WAKE is the app in front: the only time it may raise the install prompt. */
    private boolean inFront;

    /** Ten idle minutes on home turn it into the attract screen ({@link AttractMode}). */
    private static final long ATTRACT_IDLE_MS = 10 * 60 * 1000L;
    /** Local builds can shorten the wait for testing: {@code --ei attractIdle <seconds>}. */
    private long attractIdleMs = ATTRACT_IDLE_MS;
    private AttractMode attract;
    private long attractStartedMs;
    /** The last touch or stroke anywhere in WAKE; the attract screen waits on it. */
    private long lastInteractionMs = System.currentTimeMillis();
    private int lastMeterStrokes = -1;
    private final java.util.HashMap<String, View> cardFrames = new java.util.HashMap<>();
    private static final long UPDATE_CHECK_MS = 5 * 60 * 1000L;
    private final Handler updateHandler = new Handler(Looper.getMainLooper());
    private final Runnable updateTick = new Runnable() {
        @Override
        public void run() {
            if (updater != null) {
                updater.checkSoon(serverUrl);
            }
            // The morning's daily lands on the laptop while WAKE may already be open: look for new
            // comics hourly too, not only at launch (each sync sends one forced comic-sync event).
            long now = android.os.SystemClock.elapsedRealtime();
            if (!TextUtils.isEmpty(serverUrl) && now - lastComicSyncMs >= COMIC_SYNC_MS) {
                syncComics(serverUrl);
            }
            updateHandler.postDelayed(this, UPDATE_CHECK_MS);
        }
    };
    private float targetDistance;
    private float shownDistance;
    private float targetPace;
    private float shownPace;
    private float targetWatts;
    private float shownWatts;
    private float targetRate;
    private float shownRate;
    private volatile boolean autoConnect = true;
    /** Set when the user taps Close, so auto-connect does not immediately undo them. */
    private volatile boolean userClosedConnection;

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);

            if (ACTION_USB_PERMISSION.equals(action)) {
                boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                if (device != null) {
                    log(granted
                            ? "Permission granted for " + friendlyDeviceName(device)
                            : "Permission denied for " + friendlyDeviceName(device));
                    publishDeviceEvent(granted ? "permission-granted" : "permission-denied", device, true);
                    refreshDevices();
                    if (granted && !autoConnect) {
                        openSelectedDevice();
                    }
                }
            } else if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) {
                log("USB device attached");
                publishSimpleEvent("usb-attached", false);
                refreshDevices();
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                if (selectedDevice != null && device != null
                        && selectedDevice.getDeviceId() == device.getDeviceId()) {
                    log("Selected USB device detached");
                    closeCurrentConnection();
                }
                publishSimpleEvent("usb-detached", false);
                refreshDevices();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        usbManager = (UsbManager) getSystemService(Context.USB_SERVICE);
        String incomingServerUrl = normalizedServerUrl(serverUrlFromIntent(getIntent()));
        String savedServerUrl = normalizedServerUrl(
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(PREF_SERVER_URL, ""));
        // Saved beats the compile-time default: the laptop's DHCP address changes, the APK does not.
        serverUrl = firstNonEmpty(incomingServerUrl, savedServerUrl, BuildConfig.DEFAULT_SERVER_URL);
        saveServerUrl(serverUrl);
        permissionIntent = PendingIntent.getBroadcast(
                this,
                0,
                new Intent(ACTION_USB_PERMISSION),
                pendingIntentFlags());

        freshLaunch = savedInstanceState == null;
        setContentView(buildUi());
        // The root frame paints the background itself, so the window's own fill was one wasted
        // full-screen pass under every screen - real cost on the tablet's GPU (3.29).
        getWindow().setBackgroundDrawable(null);
        FrameStats.install(getWindow());
        applyAutomation(getIntent());
        gistSync = new GistSync(this, payload -> runOnUiThread(() -> {
            try {
                publishEvent("gist-sync", payload, true);
            } catch (JSONException ignored) {
                // a courtesy report to the laptop
            }
        }));
        updater = new AppUpdater(this, new AppUpdater.Host() {
            @Override
            public void report(String type, JSONObject payload) {
                runOnUiThread(() -> {
                    try {
                        publishEvent(type, payload, true);
                    } catch (JSONException ignored) {
                        // reporting only
                    }
                });
            }

            @Override
            public void updateReady(int versionCode, String versionName) {
                runOnUiThread(() -> offerUpdate());
            }
        });
        updater.onLaunch();
        if (getIntent() != null && getIntent().getBooleanExtra(AppUpdater.EXTRA_UPDATED, false)) {
            toast("WAKE updated to " + BuildConfig.VERSION_NAME);
        }
        if (personalBests.getString("tour.done") == null) {
            personalBests.putString("tour.done", "1");
            screenHost.post(() -> showHelpPage(0));
        }
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        IntentFilter filter = new IntentFilter(ACTION_USB_PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        registerReceiver(usbReceiver, filter);

        startUploader();
        startTileAnimator();
        log("Diagnostic app started. Launch this app manually; it does not replace Ergatta.");
        if (!TextUtils.isEmpty(serverUrl)) {
            log("Laptop dashboard set to " + serverUrl);
            publishSimpleEvent("app-started", true);
        }
        discoverLaptop();
        refreshDevices();
        // Catch up on a push that failed last time (no Wi-Fi), or collect a token the rower sent
        // while WAKE was closed. Late, so it never competes with connecting to the rower.
        screenHost.postDelayed(() -> syncGist("startup"), 20000);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        applyAutomation(intent);
        String incomingServerUrl = normalizedServerUrl(serverUrlFromIntent(intent));
        if (!TextUtils.isEmpty(incomingServerUrl)) {
            serverUrl = incomingServerUrl;
            saveServerUrl(serverUrl);
            serverUrlInput.setText(serverUrl);
            log("Updated laptop dashboard URL to " + serverUrl);
            publishSimpleEvent("app-linked", true);
            sendSnapshot("linked-from-browser", true);
        }
    }

    /**
     * Take the rower again when WAKE comes back on screen - but only if onStop gave it back.
     *
     * <p>onStart also runs straight after onCreate, where auto-connect already opens the port;
     * the flag stops that turning into a double open.
     */
    @Override
    protected void onResume() {
        super.onResume();
        inFront = true;
        lastInteractionMs = System.currentTimeMillis();
        AppUpdater.setFront(this);
        updateHandler.removeCallbacks(updateTick);
        updateHandler.postDelayed(updateTick, UPDATE_CHECK_MS);
    }

    /** Every touch, anywhere, is someone at the tablet: it holds off the attract screen. */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        lastInteractionMs = System.currentTimeMillis();
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onPause() {
        inFront = false;
        AppUpdater.setFront(null);
        updateHandler.removeCallbacks(updateTick);
        super.onPause();
    }

    /**
     * Raises Android's install prompt for a downloaded update - but only at a moment an install
     * (which closes WAKE) costs nothing: WAKE in front, on the home screen, no session running and
     * nobody on the machine in the last minute. Otherwise it waits: the next return home, or the
     * next five-minute check, asks again. A Cancel is not asked again until WAKE is next opened.
     */
    private void offerUpdate() {
        if (updater == null || !updater.hasOffer() || !inFront || isFinishing()) {
            return;
        }
        boolean home = screenHost != null && screenHost.getChildCount() > 0
                && screenHost.getChildAt(0) == homeScreen;
        if (!home || sessionActive || System.currentTimeMillis() - sessionLastStrokeMs < 60000L) {
            return;
        }
        // The install closes the app without an onStop: bank what onStop would have.
        saveLastSession();
        commitJourney();
        saveMeasuredCalibration();
        commitProfile(RowerProfile.MIN_MINUTES);
        saveProgress();
        // On the rower's tablet the installer confirms by itself (seen 3.32.2: nobody touched it),
        // so this is the only notice there is; elsewhere Android's prompt follows it.
        toast("Updating WAKE to " + updater.offerName() + "...");
        updater.install();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (releasedForBackground) {
            releasedForBackground = false;
            resetReopenBudget();
            if (selectedDevice != null) {
                log("WAKE is back on screen; taking the rower again");
                openSelectedDevice();
            }
        }
    }

    /**
     * Give the rower back the moment WAKE leaves the screen.
     *
     * <p>WAKE now reclaims the rower from whatever takes it while WAKE is showing. That is only
     * acceptable because it stops the instant WAKE is not: Ergatta must get the rower straight
     * back and keep working as the safe fallback. Before this, WAKE held its connection open when
     * merely backgrounded - which, with reclaiming added, would have kept stealing from Ergatta
     * out of sight.
     */
    @Override
    protected void onStop() {
        dismissAttract("leave");
        // Leaving WAKE - for Ergatta, or Home - ends the session rather than leaving it open in a
        // process Android may kill without warning. A rotation is not leaving.
        if (!isChangingConfigurations()) {
            endSession(false);
        }
        saveMeasuredCalibration();
        commitProfile(RowerProfile.MIN_MINUTES);
        saveProgress();
        if (!isChangingConfigurations() && openConnection != null) {
            releasedForBackground = true;
            publishSimpleEvent("s4-interface-released", true);
            closeCurrentConnection();
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        uiTicker.removeCallbacksAndMessages(null);
        if (demoRower != null) {
            demoRower.stop();
        }
        closeCurrentConnection();
        stopUploader();
        unregisterReceiver(usbReceiver);
        super.onDestroy();
    }

    private View buildUi() {
        // Profiles first: the records file is the active profile's, and everything below reads it.
        profiles = new RowerProfiles(this);
        // The household (local builds, from the gitignored .rowers file), then the primary rower:
        // "default to" them, so a row nobody switched for lands in the health-log rower's history.
        profiles.applySeed(BuildConfig.SEED_ROWERS);
        if (freshLaunch) {
            profiles.activatePrimaryQuietly();
        }
        boundProfileId = profiles.activeId();
        personalBests = profiles.activeRecords();
        sessionLog = SessionLog.forActiveProfile(this, profiles);
        profiles.addListener(this::onProfilesChanged);
        autoUpload = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getBoolean(PREF_STREAM, false);
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().remove(PREF_OLD_ION_TOKEN).apply();
        journeyLifetime = personalBests.get("journey.total", 0f);
        loadCalibration();
        profile.decode(personalBests.getString("profile"));
        trueUpProfile();
        progress.decode(personalBests.getString("progress"));
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(getColorCompat(R.color.background));

        screenHost = new FrameLayout(this);
        frame.addView(screenHost, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        if (BuildConfig.SCREENSHOT_UPLOAD) {
            addShotButton(frame);
        }
        addDiagnosticsDrawer(frame);

        instrumentsScreen = buildInstruments();
        homeScreen = buildHome();
        showScreen(homeScreen);
        return frame;
    }

    /**
     * A camera button on the right edge of every screen, for getting screenshots off a
     * kiosk-locked tablet: tap it and the screen goes to the laptop. The long-presses were
     * invisible and had to be remembered; this is what the rower asked for.
     *
     * <p>Local builds only - the call is inside {@code BuildConfig.SCREENSHOT_UPLOAD}, so the
     * published APK never creates it. Added before the drawer, so an open drawer covers it.
     */
    private void addShotButton(FrameLayout frame) {
        if (BuildConfig.SCREENSHOT_UPLOAD) {
            TextView shot = new TextView(this);
            shot.setText("\uD83D\uDCF7");
            shot.setTextSize(20);
            shot.setGravity(Gravity.CENTER);
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setColor(0xCC10203A);
            ring.setStroke(dp(2), getColorCompat(R.color.primary));
            shot.setBackground(ring);
            shot.setAlpha(0.8f);
            shot.setContentDescription("Send a screenshot to the laptop");
            shot.setOnClickListener(v -> captureScreenshot(screenLabel()));
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(dp(54), dp(54),
                    Gravity.END | Gravity.CENTER_VERTICAL);
            params.rightMargin = dp(10);
            frame.addView(shot, params);
            shotButton = shot;
        }
    }

    private void showScreen(View screen) {
        if (screen != homeScreen) {
            dismissAttract("screen");
        }
        // The game popup belongs to the home grid; never let it outlive a screen change.
        closeGameInfo();
        if (!shuffleSwitching) {
            if (shuffleActive) {
                // Leaving to anything else ends the shuffle; its recap follows on the next frame.
                closeShuffleLeg();
                shuffleRecapPending = true;
            }
            shuffleActive = false;
            shuffleGameView = null;
            shuffleGameScreen = null;
            if (shuffleReturnChip != null) {
                shuffleReturnChip.setVisibility(View.GONE);
            }
        }
        if (currentGame != null) {
            publishGamePerf(currentGame);
            currentGame.stop();
            currentGame = null;
        }
        screenHost.removeAllViews();
        screenHost.addView(screen, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        if (screen == homeScreen) {
            // An update that arrived mid-row is offered once the rower is back here and done.
            screenHost.postDelayed(this::offerUpdate, 1500);
            saveLastSession();
            // Going home no longer ends the row: the session runs until END SESSION, so picking
            // another game from here carries straight on.
            refreshPersonalBests();
            refreshProgress();
            if (shuffleRecapPending) {
                // The recap first; Session Art still gets its turn on the way back home.
                screenHost.post(this::showShuffleRecap);
            } else if (!sessionArtShown && sessionStrokes.size() >= 60) {
                sessionArtShown = true;
                screenHost.post(this::showSessionArt);
            }
            if (lastSessionCard != null) {
                lastSessionCard.setText(lastSessionText());
            }
        }
    }

    /* ---------- automated testing (local builds only) ---------- */

    /**
     * Lets an emulator row a game with nobody on the machine, for screenshots:
     * {@code adb shell am start -S -n <pkg>/com.codex.waterrowerdiagnostic.MainActivity
     * --ez demo true --es game "ZOMBIE RUN"}. {@code demo} starts {@link DemoRower} feeding the
     * protocol the bytes a monitor would send; {@code game} taps the home card with that title.
     * Inside {@code BuildConfig.SCREENSHOT_UPLOAD}, so the public build has neither.
     */
    private void applyAutomation(Intent intent) {
        if (BuildConfig.SCREENSHOT_UPLOAD && intent != null) {
            if (intent.getBooleanExtra("demo", false) && demoRower == null) {
                personalBests.putString("tour.done", "1");
                demoRower = new DemoRower(intent.getIntExtra("demoWatts", 130));
                // After onCreate's refreshDevices, which closes the connection and its heartbeat.
                screenHost.postDelayed(() -> {
                    log("Demo rower started - simulated monitor, no USB");
                    demoRower.start(s4Protocol::accept);
                    startStatusHeartbeat();
                }, 1500);
            }
            if (intent.hasExtra("attractIdle")) {
                attractIdleMs = Math.max(5, intent.getIntExtra("attractIdle", 600)) * 1000L;
            }
            String game = intent.getStringExtra("game");
            pendingChapter = intent.getIntExtra("chapter", -1);
            pendingProgress = intent.getFloatExtra("progress", 0f);
            pendingComic = intent.getStringExtra("comic");
            if (game != null) {
                screenHost.postDelayed(() -> {
                    View.OnClickListener action = cardActions.get(game);
                    if (action != null) {
                        showHome();
                        action.onClick(screenHost);
                    } else {
                        log("Automation: no card titled " + game);
                    }
                }, 2000);
            }
            // Screens that are not home cards:
            // --es screen RECORDS | HISTORY | PROFILES | HELP | CALIBRATE | CANYON_DRIVE | SESSION_ART
            //            | STRENGTH | STRENGTH_SAMPLE | ATTRACT | SPACE
            String screen = intent.getStringExtra("screen");
            if (screen != null) {
                screenHost.postDelayed(() -> {
                    showHome();
                    switch (screen) {
                        case "RECORDS":
                            showRecords();
                            break;
                        case "HISTORY":
                            showHistory();
                            break;
                        case "PROFILES":
                            showProfilePicker();
                            break;
                        case "HELP":
                            showHelpPage(0);
                            break;
                        case "CALIBRATE":
                            openCalibrate();
                            break;
                        case "CANYON_DRIVE":
                            openCanyon(false);
                            break;
                        case "SESSION_ART":
                            showSessionArt();
                            break;
                        case "STRENGTH":
                            showStrength(false);
                            break;
                        case "ATTRACT":
                            startAttract();
                            break;
                        case "SPACE":
                            openSpace();
                            break;
                        case "STRENGTH_SAMPLE":
                            // Generated rows, never stored, labelled SAMPLE DATA on screen: lets
                            // the compared layout be checked on an emulator whose rows are all demo.
                            showStrength(true);
                            break;
                        default:
                            log("Automation: no screen " + screen);
                    }
                }, 2000);
            }
        }
    }

    private void showHome() {
        showScreen(homeScreen);
    }

    private void showInstruments() {
        showScreen(instrumentsScreen);
        startRecorder("GAUGES");
        // The dials colour their band from the rower's own range; a switch of rower, or a session
        // folded into the profile while away, should show the moment the screen is back.
        if (speedGauge != null) {
            speedGauge.refreshZones();
            powerGauge.refreshZones();
            rateGauge.refreshZones();
        }
    }

    private void showGame(GameView game, View screen) {
        showScreen(screen);
        // gameScreen() ran while this call's arguments were being evaluated, so the title is set.
        startRecorder(lastGameTitle);
        currentGame = game;
        game.setDrag(coastDrag);
        game.setProfile(profile);
        game.setHeartRate(bleHeartRate);
        game.setMeter(s4Protocol.meter());
        game.start();
        FrameStats.arm();
    }

    /* ---------- attract screen ---------- */

    private boolean onHome() {
        return screenHost != null && screenHost.getChildCount() > 0
                && screenHost.getChildAt(0) == homeScreen;
    }

    /**
     * A stroke is someone on the machine: it holds off the attract screen and ends one that is
     * showing. The pulse meter's catch is the quick signal; the S4 counter is the backstop.
     */
    private void noteRowerActivity(S4Protocol.Status status, long strokeMsBefore) {
        int meterStrokes = status.meter.strokes;
        boolean caught = lastMeterStrokes >= 0 && meterStrokes > lastMeterStrokes;
        lastMeterStrokes = meterStrokes;
        if (caught || sessionLastStrokeMs != strokeMsBefore) {
            lastInteractionMs = System.currentTimeMillis();
            if (attract != null) {
                attract.wakeByStroke();
            }
        }
    }

    /** Once a second: ten minutes on home with no touch and no stroke starts the attract screen. */
    private void maybeStartAttract() {
        long now = System.currentTimeMillis();
        if (attract != null || !inFront || isFinishing() || diagnosticsOpen || !onHome()) {
            return;
        }
        if (now - lastInteractionMs < attractIdleMs || now - sessionLastStrokeMs < attractIdleMs) {
            return;
        }
        startAttract();
    }

    /**
     * The attract screen: words, game clips and the household's week, cycling until someone rows
     * or touches the screen. An overlay above the home (and any popup on it), under the camera
     * button and the drawer, so nothing underneath changes and dismissing it leaves home exactly
     * as it was.
     */
    private void startAttract() {
        if (attract != null || screenHost == null) {
            return;
        }
        if (!onHome()) {
            showHome();
        }
        saveProgress();
        long today = RegattaGame.today();
        List<AttractScript.Rower> rowers = new ArrayList<>();
        for (RowerProfiles.Profile pr : profiles.list()) {
            boolean active = pr.id.equals(profiles.activeId());
            PersonalBests pb = active ? personalBests : profiles.recordsFor(pr.id);
            Progress pg = active ? progress : new Progress();
            if (!active) {
                pg.decode(pb.getString("progress"));
            }
            float km = active ? (float) ((journeyLifetime + Math.max(0, journeySession)) / 1000.0)
                    : pb.get("journey.total", 0f) / 1000f;
            long last = pg.lastRowDay();
            double xp = pg.totalXp();
            int level = Progress.levelFor(xp);
            int toNext = (int) Math.ceil(Progress.xpForLevel(level + 1) - xp);
            rowers.add(new AttractScript.Rower(pr.name, pr.colour, pg.minutesOn(today),
                    pg.weekMinutes(today), pg.weekMinutes(Progress.weekStart(today) - 1),
                    pg.goalMinutes(), pg.streak(today),
                    last < 0 ? -1 : (int) Math.max(0, today - last), km, level, toNext));
        }
        List<String> titles = new ArrayList<>(cardSpecs.keySet());
        java.util.Collections.sort(titles);
        List<AttractScript.Game> games = new ArrayList<>();
        for (String title : titles) {
            if (GameInfo.of(title) == null
                    || !GamePreviewView.hasClip(this, GameInfo.previewAsset(title))) {
                continue;
            }
            Object[] spec = cardSpecs.get(title);
            games.add(new AttractScript.Game(title, (Integer) spec[1],
                    attractRecordLine((String) spec[2], (String) spec[3])));
        }
        AttractScript script = new AttractScript(rowers, games, System.currentTimeMillis());
        attract = new AttractMode(this, script, new AttractMode.Host() {
            @Override
            public void attractDone(String reason) {
                dismissAttract(reason);
            }

            @Override
            public void attractPlay(String title) {
                dismissAttract("play");
                View card = cardFrames.get(title);
                if (card != null && onHome()) {
                    card.performClick();
                }
            }

            @Override
            public GamePreviewView preview(String title) {
                Object[] spec = cardSpecs.get(title);
                if (spec == null) {
                    return null;
                }
                return new GamePreviewView(MainActivity.this, (GameIconView.Kind) spec[0],
                        (Integer) spec[1], GameInfo.previewAsset(title));
            }
        });
        ViewGroup root = (ViewGroup) screenHost.getParent();
        int index = root.indexOfChild(screenHost) + 1;
        if (gameInfoSheet != null && gameInfoSheet.getParent() == root) {
            index = root.indexOfChild(gameInfoSheet) + 1;
        }
        root.addView(attract, index, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // The home's pictures hold still underneath: nobody can see them.
        for (GameIconView icon : homeIcons) {
            icon.setIdle(true);
        }
        GameFlipbookView.pauseUnder(attract);
        attractStartedMs = System.currentTimeMillis();
        try {
            JSONObject payload = new JSONObject();
            payload.put("idleSeconds", Math.round((attractStartedMs - lastInteractionMs) / 1000.0));
            payload.put("rowers", rowers.size());
            payload.put("games", games.size());
            publishEvent("attract-started", payload, true);
        } catch (JSONException ignored) {
            // reporting only
        }
    }

    /** The line under a game's clip: the rower's record as a challenge, or null if unplayed. */
    private String attractRecordLine(String key, String caption) {
        if (key == null) {
            return null;
        }
        String best = cardBestText(key, caption);
        if (best == null || best.startsWith("NEW")) {
            return null;
        }
        if (key.startsWith("story.")) {
            String id = key.substring("story.".length());
            if (!personalBests.has(id + ".seconds") && !personalBests.has(id + ".runs")) {
                return null;
            }
            return "YOU'RE ON " + best + "  \u00B7  KEEP GOING";
        }
        if (key.equals("comics.panels")) {
            return best.toUpperCase(Locale.US) + " READ  \u00B7  KEEP READING";
        }
        return "YOUR BEST  " + best + "  \u00B7  BEAT IT";
    }

    private void dismissAttract(String reason) {
        AttractMode a = attract;
        if (a == null) {
            return;
        }
        attract = null;
        ViewGroup parent = (ViewGroup) a.getParent();
        if (parent != null) {
            parent.removeView(a);   // detaching restarts the home's flipbooks
        }
        if (gameInfoSheet != null) {
            GameFlipbookView.pauseUnder(gameInfoSheet);
        } else {
            for (GameIconView icon : homeIcons) {
                icon.setIdle(false);
            }
        }
        lastInteractionMs = System.currentTimeMillis();
        try {
            JSONObject payload = new JSONObject();
            payload.put("reason", reason);
            payload.put("seconds", Math.round((lastInteractionMs - attractStartedMs) / 1000.0));
            publishEvent("attract-ended", payload, true);
        } catch (JSONException ignored) {
            // reporting only
        }
    }

    /* ---------- home ---------- */

    private View buildHome() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(10), dp(12), dp(8));

        // Header: name, records, streaming, exit. Kept to one line so the grid gets the height.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText(APP_NAME);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(30);
        title.setLetterSpacing(0.2f);
        title.setTextColor(getColorCompat(R.color.primary));
        if (BuildConfig.SCREENSHOT_UPLOAD) {
            title.setOnLongClickListener(v -> {
                captureScreenshot("home");
                return true;
            });
        }
        header.addView(title);
        TextView sub = new TextView(this);
        sub.setText("  v" + BuildConfig.VERSION_NAME);
        sub.setTextSize(11);
        sub.setTextColor(getColorCompat(R.color.text_faint));
        header.addView(sub);
        TextView homeClock = pacificClock(24);
        homeClock.setGravity(Gravity.CENTER);
        header.addView(homeClock, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        // Who is rowing: a dot in the rower's colour and their name, tap to switch or add.
        profileChip = chip("");
        profileChip.setOnClickListener(v -> showProfilePicker());
        header.addView(profileChip);
        refreshProfileChip();
        TextView records = chip("RECORDS");
        records.setOnClickListener(v -> showRecords());
        header.addView(records);
        homeSessionChip = sessionChip();
        header.addView(homeSessionChip);
        TextView history = chip("HISTORY");
        history.setOnClickListener(v -> showHistory());
        header.addView(history);
        TextView calibrate = chip("CALIBRATE");
        calibrate.setOnClickListener(v -> openCalibrate());
        header.addView(calibrate);
        streamToggle = chip(autoUpload ? "STREAM ON" : "STREAM OFF");
        streamToggle.setOnClickListener(v -> setStreaming(!autoUpload));
        header.addView(streamToggle);
        TextView exit = new TextView(this);
        exit.setText("✕");
        exit.setTextSize(24);
        exit.setPadding(dp(18), dp(8), dp(8), dp(8));
        exit.setTextColor(getColorCompat(R.color.text_faint));
        exit.setOnClickListener(v -> confirmExit());
        header.addView(exit);
        root.addView(header);

        // Reasons to come back: the week's goal, the level and the streak, and a way back in.
        LinearLayout progressRow = new LinearLayout(this);
        progressRow.setOrientation(LinearLayout.HORIZONTAL);
        progressRow.setGravity(Gravity.CENTER_VERTICAL);
        progressView = new HomeProgressView(this);
        progressView.setOnLongClickListener(v -> {
            float[] goals = {30f, 60f, 90f, 120f, 180f};
            float current = progress.goalMinutes();
            float next = goals[0];
            for (int i = 0; i < goals.length; i++) {
                if (goals[i] == current) {
                    next = goals[(i + 1) % goals.length];
                }
            }
            progress.setGoalMinutes(next);
            saveProgress();
            refreshProgress();
            toast("Weekly goal: " + Math.round(next) + " minutes");
            return true;
        });
        progressRow.addView(progressView, new LinearLayout.LayoutParams(0, dp(58), 1f));
        strengthTile = new StrengthTileView(this);
        strengthTile.setOnClickListener(v -> showStrength(false));
        LinearLayout.LayoutParams strengthParams = new LinearLayout.LayoutParams(dp(330), dp(58));
        strengthParams.leftMargin = dp(6);
        progressRow.addView(strengthTile, strengthParams);
        continueChip = chip("CONTINUE");
        continueChip.setOnClickListener(v -> {
            View.OnClickListener action = cardActions.get(continueTitle());
            if (action != null) {
                action.onClick(v);
            } else {
                toast("Pick a game - CONTINUE will bring you back to it");
            }
        });
        progressRow.addView(continueChip);
        TextView artChip = chip("SESSION ART");
        artChip.setOnClickListener(v -> showSessionArt());
        progressRow.addView(artChip);
        TextView helpChip = chip("HELP");
        helpChip.setOnClickListener(v -> showHelpPage(0));
        progressRow.addView(helpChip);
        root.addView(progressRow, marginTop(dp(4)));
        root.addView(buildSessionBanner(), marginTop(dp(6)));

        // Every game on one screen: a fixed grid sized from the display, no scrolling.
        java.util.List<View> cards = new java.util.ArrayList<>();
        int accent = getColorCompat(R.color.primary);
        int blue = getColorCompat(R.color.accent_blue);
        int warn = getColorCompat(R.color.warn);
        int bad = getColorCompat(R.color.bad);
        cards.add(gridCard("GAUGES", GameIconView.Kind.GAUGES, accent, null, null, v -> showInstruments()));
        cards.add(gridCard("SHUFFLE", GameIconView.Kind.SHUFFLE, 0xFFB48CFF, "shuffle.minutes", "min", v -> startShuffle()));
        // 3.35: every drive fires the water cannon - Starship's template, the rower as a pump.
        cards.add(gridCard("FIRE BRIGADE", GameIconView.Kind.FIRE, 0xFFFF6B35, "fire.best", "saved", v -> openFireBrigade()));
        // 3.36.2: the 3D dogfight, moved out of the diagnostics drawer - nobody found it there.
        cards.add(gridCard("SPACE", GameIconView.Kind.STARSHIP, 0xFF8FA8FF, "space.best", "", v -> openSpace()));
        // 3.29: story campaigns, the rower's request - up front where they are seen first.
        cards.add(gridCard("STARSHIP", GameIconView.Kind.STARSHIP, 0xFF7FB2FF, "story.starship", "", v -> openStarship()));
        cards.add(gridCard("DUNGEON", GameIconView.Kind.DUNGEON, 0xFFFF9A4D, "story.dungeon", "", v -> openDungeon()));
        cards.add(gridCard("COMICS", GameIconView.Kind.COMICS, 0xFFFFD23F, "comics.panels", "", v -> openComics()));
        cards.add(gridCard("ZONE ROW", GameIconView.Kind.ZONEROW, warn, "zonerow.10", "m", v -> openZoneRow()));
        cards.add(gridCard("RIVER", GameIconView.Kind.RIVER, 0xFF5AA7D6, "river.km", "km", v -> openGame(new RiverExplorerGame(this, personalBests), "RIVER EXPLORER")));
        cards.add(gridCard("COACH", GameIconView.Kind.COACH, accent, "coach.score", "score", v -> openGame(new StrokeCoachGame(this, personalBests), "STROKE COACH")));
        cards.add(gridCard("ZOMBIE RUN", GameIconView.Kind.ZOMBIE, bad, "zombie.150", "m", v -> openZombieRun()));
        cards.add(gridCard("ROW RUNNER", GameIconView.Kind.RUNNER, 0xFFE84C3D, "runner.distance", "m", v -> openRowRunner()));
        cards.add(gridCard("COAST FLIGHT", GameIconView.Kind.FLY, 0xFF7FC6EE, null, null, v -> openCoastFlight()));
        cards.add(gridCard("SKYLINE", GameIconView.Kind.CITY, 0xFF9A6BB0, "city.blocks", "blocks", v -> openSkyline()));
        cards.add(gridCard("WAVE RIDER", GameIconView.Kind.SURF, 0xFF7FC6EE, "surf.score", "pts", v -> openWaveRider()));
        cards.add(gridCard("CANYON", GameIconView.Kind.CANYON, warn, "canyon.gates", "gates", v -> openCanyon(true)));
        // 3.35: cut on the rower's review of what actually gets rowed - ROCKET LAUNCH, MEGA PULL,
        // CREW BOAT, REGATTA, NIGHT GRID and TUG OF WAR. Their games, records and ghosts stay; one line
        // here brings a card back. HEAD RACE lives on inside RACE as its PACK mode.
        cards.add(gridCard("RACE", GameIconView.Kind.GHOST, blue, "time.1000", "1k", v -> openRace()));
        // COLLECTOR and DAILY ROW left the grid in 3.29 (the two least rowed, 22 and 28 rowing
        // samples); Collector still deals in SHUFFLE. Their records stay in RECORDS.

        // Columns from the screen AND the card count: whichever gives each card the biggest moving
        // picture, where a card is the picture over one line of text and the picture is never
        // taller than GameFlipbookView.MIN_ASPECT (nor counted wider than 2.3:1, which only crops).
        // A near tie goes to fewer columns. At 1920x1080 that is 6 across for 19-24 cards and 7
        // from 25 - adding games never needs this touched.
        android.util.DisplayMetrics screen = getResources().getDisplayMetrics();
        float gridW = screen.widthPixels - dp(24);
        float gridH = screen.heightPixels - dp(175);  // header, progress, session banner, footer line
        int cols = 3;
        float bestPicture = 0f;
        for (int c = 2; c <= 8; c++) {
            int r = (cards.size() + c - 1) / c;
            float pw = gridW / c - dp(6) - dp(10);            // cell margins, card padding
            float ph = gridH / r - dp(6) - dp(9) - dp(24);    // ... and the title line
            ph = Math.min(ph, pw / GameFlipbookView.MIN_ASPECT);
            pw = Math.min(pw, ph * 2.3f);
            if (ph > 0 && pw * ph > bestPicture * 1.04f) {
                bestPicture = pw * ph;
                cols = c;
            }
        }
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        int rows = (cards.size() + cols - 1) / cols;
        for (int rIdx = 0; rIdx < rows; rIdx++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int cIdx = 0; cIdx < cols; cIdx++) {
                int i = rIdx * cols + cIdx;
                View cell = i < cards.size() ? cards.get(i) : new View(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                row.addView(cell, lp);
            }
            grid.addView(row, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        // The pictures size themselves to the cell the grid produces. Their loops (and the drawn
        // icons on cards without one) run on one clock, staggered in reading order a little over
        // a third of a second apart, so the grid never turns over in unison.
        for (int i = 0; i < homeFlipbooks.size(); i++) {
            homeFlipbooks.get(i).setPhase(i * 0.41f);
        }

        LinearLayout.LayoutParams gridParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        gridParams.topMargin = dp(8);
        root.addView(grid, gridParams);

        lastSessionCard = new TextView(this);
        lastSessionCard.setText(lastSessionText());
        lastSessionCard.setTextSize(10);
        lastSessionCard.setTextColor(getColorCompat(R.color.text_faint));
        lastSessionCard.setPadding(dp(4), dp(6), 0, 0);
        root.addView(lastSessionCard);
        return root;
    }

    /**
     * A grid card: a looping picture of the game filling the top ({@link GameFlipbookView}, the
     * drawn icon where there is no clip), and the name and personal best on one line under it,
     * with a NEW LOOK pill on cards whose game was redrawn. Tapping opens the game's popup
     * (preview, what it measures, tasks, START); GAUGES still opens directly. {@code cardActions}
     * keeps the bare action, so CONTINUE and the emulator automation still open the game with no
     * popup in between.
     */
    private View gridCard(String title, GameIconView.Kind icon, int color, String pbKey,
                          String pbCaption, View.OnClickListener onTap) {
        int surface = getColorCompat(R.color.surface);
        FrameLayout frame = new FrameLayout(this);
        GradientDrawable cardBack = new GradientDrawable();
        cardBack.setColor(surface);
        cardBack.setCornerRadius(dp(10));
        frame.setBackground(cardBack);
        frame.setClickable(true);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(5), dp(5), dp(5), dp(4));
        frame.addView(card, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        cardActions.put(title, onTap);
        cardSpecs.put(title, new Object[]{icon, color, pbKey, pbCaption});
        cardFrames.put(title, frame);
        View.OnClickListener launch = v -> {
            if (!"GAUGES".equals(title)) {
                personalBests.putString("last.game", title);
            }
            onTap.onClick(v);
        };
        frame.setOnClickListener(v -> {
            if (GameInfo.of(title) == null) {
                launch.onClick(v);
            } else {
                showGameInfo(title, launch);
                // The pictures hold still under the popup, which plays its own clip.
                GameFlipbookView.pauseUnder(gameInfoSheet);
            }
        });

        // The game itself, looping: as big as the card allows, the drawn icon where no clip exists.
        GameFlipbookView picture = new GameFlipbookView(this, GameInfo.previewId(title), icon,
                color, surface);
        if ("SHUFFLE".equals(title)) {
            picture.playMontage(shuffleMontageTitles());   // the dealt games back to back, two loops each
        }
        card.addView(picture, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        homeIcons.add(picture.icon());
        homeFlipbooks.add(picture);

        // Name left, best right, on one line under the picture - read from the seat, so 15sp.
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(dp(3), dp(5), dp(3), 0);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(15f);
        t.setLetterSpacing(0.05f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(getColorCompat(R.color.text_primary));
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        footer.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView pb = new TextView(this);
        pb.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        pb.setTextSize(13);
        pb.setGravity(Gravity.END);
        pb.setTextColor(color);
        pb.setSingleLine(true);
        pb.setIncludeFontPadding(false);
        pb.setTag(pbKey == null ? "" : pbKey + "|" + pbCaption);
        LinearLayout.LayoutParams pbParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pbParams.leftMargin = dp(6);
        footer.addView(pb, pbParams);
        pbLabels.add(pb);
        card.addView(footer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        if (GameInfo.newLookVersion(title) != null) {
            TextView badge = GameInfoSheet.pill(this, GameInfo.brandNew(title) ? "NEW" : "NEW LOOK", color, 13);
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.END);
            bp.topMargin = dp(10);
            bp.rightMargin = dp(10);
            frame.addView(badge, bp);
            newLookBadges.put(title, badge);
        }
        return frame;
    }

    /** NEW LOOK shows until this rower has opened the card's popup since the redraw. */
    private boolean newLookUnseen(String title) {
        String version = GameInfo.newLookVersion(title);
        return version != null && !version.equals(personalBests.getString(GameInfo.seenKey(title)));
    }

    private void refreshNewLookBadges() {
        for (java.util.Map.Entry<String, TextView> e : newLookBadges.entrySet()) {
            e.getValue().setVisibility(newLookUnseen(e.getKey()) ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * The game popup: an overlay over the home grid, under the camera button and the drawer. START
     * runs exactly what the card used to run on a tap; CANYON gets FLY and DRIVE.
     */
    private void showGameInfo(String title, View.OnClickListener launch) {
        GameInfo info = GameInfo.of(title);
        Object[] spec = cardSpecs.get(title);
        if (info == null || spec == null || screenHost == null) {
            launch.onClick(screenHost);
            return;
        }
        closeGameInfo();
        GameIconView.Kind kind = (GameIconView.Kind) spec[0];
        int color = (Integer) spec[1];
        String best = spec[2] == null ? null : cardBestText((String) spec[2], (String) spec[3]);
        String version = GameInfo.newLookVersion(title);
        String newLook = newLookUnseen(title) ? version : null;
        if (version != null) {
            personalBests.putString(GameInfo.seenKey(title), version);
            refreshNewLookBadges();
        }
        java.util.List<GameInfoSheet.Start> starts = new java.util.ArrayList<>();
        if ("CANYON".equals(title)) {
            starts.add(new GameInfoSheet.Start("FLY", () -> launch.onClick(screenHost)));
            starts.add(new GameInfoSheet.Start("DRIVE", () -> {
                personalBests.putString("last.game", title);
                openCanyon(false);
            }));
        } else {
            starts.add(new GameInfoSheet.Start("START", () -> launch.onClick(screenHost)));
        }
        gameInfoSheet = new GameInfoSheet(this, info, kind, color, best, newLook,
                GameInfo.tasks(title, personalBests, profile), starts, this::onGameInfoClosed);
        // Straight above the screens: the camera button and the diagnostics drawer stay on top.
        ViewGroup root = (ViewGroup) screenHost.getParent();
        root.addView(gameInfoSheet, root.indexOfChild(screenHost) + 1, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        for (GameIconView icon : homeIcons) {
            icon.setIdle(true);
        }
    }

    private void closeGameInfo() {
        if (gameInfoSheet != null) {
            gameInfoSheet.close();   // calls onGameInfoClosed
        }
    }

    private void onGameInfoClosed() {
        gameInfoSheet = null;
        for (GameIconView icon : homeIcons) {
            icon.setIdle(false);
        }
    }

    /** A record as the card shows it ("482 m", "4 gates"), or null when there is none yet. */
    private String cardBestText(String key, String caption) {
        if (key.equals("story.starship")) {
            return StarshipGame.cardLine(personalBests);
        }
        if (key.equals("story.dungeon")) {
            return DungeonGame.cardLine(personalBests);
        }
        if (key.equals("comics.panels")) {
            return ComicGame.cardLine(personalBests);
        }
        if (key.equals("space.best")) {
            return personalBests.has(key) ? SpaceGame.cardLine(personalBests) : null;
        }
        if (!personalBests.has(key)) {
            return null;
        }
        float v = personalBests.get(key, 0);
        String shown = key.startsWith("time.") || key.startsWith("run.streak")
                ? PersonalBests.formatTime(v)
                : key.startsWith("intervals.") ? Math.round(v) + "%"
                : key.equals("journey.total")
                        ? String.format(Locale.US, "%.1f km", v / 1000f)
                : key.startsWith("storm.") || key.startsWith("tug.")
                        ? PersonalBests.formatTime(v)
                : key.equals("dive.joules") ? String.format(Locale.US, "%.0f m", v / 1000f)
                : key.equals("rocket.altitude") ? String.format(Locale.US, "%.0f km", v / 1000f)
                : key.equals("regatta.best") ? RegattaGame.DIVISIONS[Math.max(0, Math.min(RegattaGame.DIVISIONS.length - 1, Math.round(v) - 1))]
                : key.equals("river.km") ? String.format(Locale.US, "%.1f", v)
                : key.startsWith("zombie.") || key.equals("runner.distance")
                        ? String.valueOf(Math.round(v))
                : String.valueOf(Math.round(v));
        return caption == null || caption.isEmpty() ? shown : shown + " " + caption;
    }

    private void refreshPersonalBests() {
        for (TextView pb : pbLabels) {
            String tag = String.valueOf(pb.getTag());
            if (tag.isEmpty()) {
                pb.setText("");
                continue;
            }
            String key = tag.substring(0, tag.indexOf('|'));
            String caption = tag.substring(tag.indexOf('|') + 1);
            String shown = cardBestText(key, caption);
            if (shown == null) {
                pb.setText("\u2014");
                pb.setTextColor(getColorCompat(R.color.text_faint));
                continue;
            }
            pb.setText(shown);
        }
        refreshNewLookBadges();
    }

    /** Streaming costs CPU the graphics need; off by default, remembered when changed. */
    private void setStreaming(boolean on) {
        autoUpload = on;
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().putBoolean(PREF_STREAM, on).apply();
        if (streamCheckBox != null && streamCheckBox.isChecked() != on) {
            streamCheckBox.setChecked(on);
        }
        if (streamToggle != null) {
            streamToggle.setText(on ? "STREAM ON" : "STREAM OFF");
        }
        log("Streaming to laptop " + (on ? "on" : "off"));
    }

    private String streamLabel() {
        return autoUpload
                ? "Streaming to laptop: ON  \u00b7  tap to turn off for smoother graphics"
                : "Streaming to laptop: OFF  \u00b7  tap to turn on";
    }

    private void trackJourney(S4Protocol.Status status) {
        if (status.watts > 0) {
            if (sessionFirstStrokeMs == 0) {
                sessionFirstStrokeMs = System.currentTimeMillis();
                sessionStartMetres = journeyLifetime + journeySession;
            }
            sessionWattSum += status.watts;
            sessionWattSamples++;
        }
        int d = status.distanceMeters > 0 ? status.distanceMeters : 0;
        if (d <= 0) {
            return;
        }
        if (journeyBase < 0 || d < journeyBase) {
            // First reading, or the monitor was reset: bank what we had and start a new base.
            commitJourney();
            journeyBase = d;
            journeySession = 0;
            return;
        }
        journeySession = d - journeyBase;
    }

    /**
     * Metres rowed since this session's first stroke. Not journeySession: that is folded into the
     * lifetime total every minute, so on the tablet "Last session" read 46 m and Session Art 0 m.
     */
    private double sessionMetres() {
        return sessionStartMetres < 0 ? 0 : Math.max(0, journeyLifetime + journeySession - sessionStartMetres);
    }

    /** Remembers this session's headline numbers for the home screen. */
    private void saveLastSession() {
        // While a session runs, "last session" is that session so far; endSession writes the
        // final figures. Before 3.25.0 this was everything since the app opened.
        if (sessionActive && recorder != null) {
            if (recorder.metres() >= 20f) {
                personalBests.putString("last.session", String.format(Locale.US, "%d|%d|%d",
                        Math.round(recorder.metres()), Math.round(recorder.seconds()),
                        Math.round(recorder.averageWatts())));
            }
            return;
        }
        if (sessionFirstStrokeMs == 0 || sessionMetres() < 20) {
            return;
        }
        float seconds = (System.currentTimeMillis() - sessionFirstStrokeMs) / 1000f;
        personalBests.putString("last.session", String.format(Locale.US, "%d|%d|%d",
                Math.round(sessionMetres()), Math.round(seconds),
                sessionWattSamples > 0 ? Math.round(sessionWattSum / sessionWattSamples) : 0));
    }

    private String lastSessionText() {
        String raw = personalBests.getString("last.session");
        if (raw == null) {
            return "No session yet. Quick Row or a game will fill this in.";
        }
        String[] p = raw.split("\\|");
        if (p.length < 3) {
            return "";
        }
        return String.format(Locale.US, "Last session:  %s m  \u00b7  %s  \u00b7  %s W average",
                p[0], PersonalBests.formatTime(Float.parseFloat(p[1])), p[2]);
    }

    /** Folds the current session into the lifetime total and persists it. */
    private void commitJourney() {
        if (journeySession > 0) {
            journeyLifetime += journeySession;
            journeySession = 0;
            if (journeyBase >= 0) {
                journeyBase = -1;
            }
            personalBests.recordHighest("journey.total", (float) journeyLifetime);
        }
    }

    /* ---------- pace boat ---------- */

    // Horde paces for Zombie Run, around the measured 2:08 median (3221 samples; best 1:59).
    private static final float[] PACE_CHOICES = {145f, 138f, 132f, 126f, 120f, 114f};
    private static final int[] DISTANCE_CHOICES = {500, 1000, 2000, 5000};

    /** A game with no controls of its own: the standard chrome and vitals strip. */
    private void openGame(GameView game, String title) {
        showGame(game, gameScreen(title, game, null));
    }

    /** RACE: one card, four opponents. Pace choices sit around the rower's own typical split. */
    private void openRace() {
        GhostRaceGame game = new GhostRaceGame(this, personalBests);
        game.setProfile(profile);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        // 3.35: HEAD RACE folded in here - the pack of crews is the other mode.
        TextView modeChip = chip("MODE: DUEL");
        modeChip.setOnClickListener(v -> openHeadRace());
        row.addView(modeChip);
        TextView who = chip("VS " + game.opponent().label);
        TextView pace = chip(PersonalBests.formatPace(game.targetPace()) + " /500");
        who.setOnClickListener(v -> {
            game.nextOpponent();
            who.setText("VS " + game.opponent().label);
            pace.setVisibility(game.opponent() == GhostRaceGame.Opponent.PACE ? View.VISIBLE : View.GONE);
        });
        row.addView(who);
        int typical = (int) Math.round(profile.typicalSplit());
        final float[] choices = {typical + 12, typical + 6, typical + 2, typical - 2, typical - 6, typical - 12};
        pace.setOnClickListener(v -> {
            int i = 0;
            for (int k = 0; k < choices.length; k++) {
                if (choices[k] == game.targetPace()) {
                    i = (k + 1) % choices.length;
                }
            }
            game.choosePace(choices[i]);
            pace.setText(PersonalBests.formatPace(choices[i]) + " /500");
            game.start();
        });
        pace.setVisibility(View.GONE);
        row.addView(pace);
        TextView dist = chip(game.raceMeters() + " m");
        dist.setOnClickListener(v -> {
            int i = 0;
            for (int k = 0; k < DISTANCE_CHOICES.length; k++) {
                if (DISTANCE_CHOICES[k] == game.raceMeters()) {
                    i = (k + 1) % DISTANCE_CHOICES.length;
                }
            }
            game.setRaceMeters(DISTANCE_CHOICES[i]);
            dist.setText(DISTANCE_CHOICES[i] + " m");
            game.start();
        });
        row.addView(dist);
        TextView share = chip("SHARE");
        share.setOnClickListener(v -> shareRecording(game));
        row.addView(share);
        TextView importChip = chip("IMPORT");
        importChip.setOnClickListener(v -> importRecording(game));
        row.addView(importChip);
        showGame(game, gameScreen("RACE", game, row));
    }

    /** CANYON: fly through rings on speed, or drive the gorge (steered by the handle sensor). */
    private void openCanyon(boolean fly) {
        GameView game = fly ? new CanyonFlightGame(this, personalBests) : new CanyonChaseGame(this, personalBests);
        TextView mode = chip(fly ? "MODE: FLY" : "MODE: DRIVE");
        mode.setOnClickListener(v -> openCanyon(!fly));
        showGame(game, gameScreen("CANYON", game, mode));
    }

    private void openTugOfWar() {
        TugOfWarGame game = new TugOfWarGame(this, personalBests);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView lvl = chip("level " + game.level());
        lvl.setOnClickListener(v -> {
            int next = game.level() % 5 + 1;
            game.setLevel(next);
            lvl.setText("level " + next);
            game.start();
        });
        row.addView(lvl);
        showGame(game, gameScreen("TUG OF WAR", game, row));
    }

    private void openHeadRace() {
        HeadRaceGame game = new HeadRaceGame(this, personalBests);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView dist = chip(game.raceMeters() + " m");
        dist.setOnClickListener(v -> {
            int i = 0;
            for (int k = 0; k < DISTANCE_CHOICES.length; k++) {
                if (DISTANCE_CHOICES[k] == game.raceMeters()) {
                    i = (k + 1) % DISTANCE_CHOICES.length;
                }
            }
            game.setRaceMeters(DISTANCE_CHOICES[i]);
            dist.setText(DISTANCE_CHOICES[i] + " m");
            game.start();
        });
        row.addView(dist);
        TextView modeChip = chip("MODE: PACK");
        modeChip.setOnClickListener(v -> openRace());
        row.addView(modeChip, 0);
        showGame(game, gameScreen("RACE", game, row));
    }

    private void openStarship() {
        StarshipGame game = new StarshipGame(this, personalBests);
        showGame(game, gameScreen("STARSHIP", game, null));
        if (pendingChapter >= 0) {
            game.debugJump(pendingChapter, pendingProgress);
            pendingChapter = -1;
        }
    }

    private void openFireBrigade() {
        FireBrigadeGame game = new FireBrigadeGame(this, personalBests);
        showGame(game, gameScreen("FIRE BRIGADE", game, null));
        if (pendingChapter >= 0) {
            game.debugJump(pendingChapter, pendingProgress);
            pendingChapter = -1;
        }
    }

    private void openDungeon() {
        DungeonGame game = new DungeonGame(this, personalBests);
        showGame(game, gameScreen("DUNGEON", game, null));
        if (pendingChapter >= 0) {
            game.debugJump(pendingChapter, pendingProgress);
            pendingChapter = -1;
        }
    }

    /** COMICS (3.31): the shelf pops up first; SHELF in the header goes back to it. */
    private void openComics() {
        ComicGame game = new ComicGame(this, personalBests, kind -> {
            try {
                JSONObject p = new JSONObject();
                p.put("kind", kind);
                if (demoRower != null) {
                    p.put("sim", true); // the laptop keeps the rower's wish list, not the emulator's
                }
                publishEvent("comic-request", p, true);
            } catch (JSONException ignored) {
                // a request that cannot be built is simply not sent
            }
        });
        if (pendingComic != null) {
            game.debugOpen(pendingComic, pendingChapter);
            pendingComic = null;
            pendingChapter = -1;
        }
        TextView shelfChip = chip("SHELF");
        shelfChip.setOnClickListener(v -> game.showShelf());
        showGame(game, gameScreen("COMICS", game, shelfChip));
    }

    private void openCollector() {
        CollectorGame game = new CollectorGame(this, personalBests);
        showGame(game, gameScreen("COLLECTOR", game, null));
    }

    /* ---------- shuffle ---------- */

    private interface GameMaker {
        GameView make();
    }

    private static final String[] SHUFFLE_TITLES = {
            "ZOMBIE RUN", "ROW RUNNER", "SKYLINE", "WAVE RIDER", "CANYON", "ROCKET LAUNCH", "MEGA PULL",
            "RACE", "CREW BOAT", "NIGHT GRID", "HEAD RACE", "TUG OF WAR", "COLLECTOR", "RIVER EXPLORER",
            "STROKE COACH", "FIRE BRIGADE"};

    /**
     * The games SHUFFLE deals from. Left out on purpose: Coast Flight (its map takes a while to load
     * and needs internet), Zone Row (its own timed piece, without the vitals strip), and Regatta and
     * Daily Row (once a day - a random visit would spend the ranked race or the day's challenge).
     */
    private GameView shuffleGame(int i) {
        GameMaker[] makers = {
                () -> new ZombieRunGame(this, personalBests),
                () -> new RowRunnerGame(this, personalBests),
                () -> new SkylineGame(this, personalBests),
                () -> new WaveRiderGame(this, personalBests),
                () -> new CanyonFlightGame(this, personalBests),
                () -> new RocketLaunchGame(this, personalBests),
                () -> new MegaPullGame(this, personalBests),
                () -> new GhostRaceGame(this, personalBests),
                () -> new CrewBoatGame(this, personalBests),
                () -> new NightGridGame(this, personalBests),
                () -> new HeadRaceGame(this, personalBests),
                () -> new TugOfWarGame(this, personalBests),
                () -> new CollectorGame(this, personalBests),
                () -> new RiverExplorerGame(this, personalBests),
                () -> new StrokeCoachGame(this, personalBests),
                () -> new FireBrigadeGame(this, personalBests)};
        return makers[i].make();
    }

    private void startShuffle() {
        shuffleAccumSeconds = 0;
        shuffleRecapPending = false;
        shuffleScore = 0;
        shuffleStreak = 0;
        shuffleLastStrokes = -1;
        shuffleWattSum = 0;
        shuffleWattSamples = 0;
        shuffleLegs.clear();
        shuffleLeg = null;
        shuffleLocked = false;
        shuffleCurrent = -1;
        shuffleDeck = 0;
        shuffleDealtThisRound = 0;
        shuffleRoundNumber = 1;
        shuffleRoundsDone = 0;
        shuffleBossRound = false;
        shuffleBossBeaten = false;
        shuffleBossesBeaten = 0;
        shuffleWildcard = ShuffleOverlayView.WILD_NONE;
        shuffleLastStrokeMs = System.currentTimeMillis();
        shuffleMystery = "1".equals(personalBests.getString("shuffle.mystery"));
        String savedDeck = personalBests.getString("shuffle.deck");
        for (int d = 0; d < SHUFFLE_DECKS.length; d++) {
            if (SHUFFLE_DECKS[d].equals(savedDeck) && (d != SHUFFLE_LOCKED_DECK || gauntletUnlocked())) {
                shuffleDeck = d;
            }
        }
        shuffleBag = new ShuffleBag(shuffleDeckGames(shuffleDeck), new java.util.Random());
        shuffleRoundSize = Math.min(SHUFFLE_ROUND_GAMES, shuffleBag.poolSize());
        if (shuffleOverlay == null) {
            shuffleOverlay = new ShuffleOverlayView(this, new ShuffleOverlayView.Source() {
                @Override
                public double secondsLeft() {
                    return shuffleSecondsLeft();
                }

                @Override
                public String nextTitle() {
                    return shuffleUpcomingTitle();
                }
            });
        }
        shuffleActive = true;
        dealShuffle(0f);
    }

    /** What SHUFFLE's home card plays: every game the ALL deck deals, not the cut cards (3.35). */
    private static String[] shuffleMontageTitles() {
        int[] all = SHUFFLE_DECK_GAMES[0];
        String[] titles = new String[all.length];
        for (int i = 0; i < all.length; i++) {
            titles[i] = SHUFFLE_TITLES[all[i]];
        }
        return titles;
    }

    /** A deck's games, as indices into SHUFFLE_TITLES. */
    private int[] shuffleDeckGames(int deck) {
        int[] games = SHUFFLE_DECK_GAMES[deck];
        if (games == null) {
            games = new int[SHUFFLE_TITLES.length];
            for (int i = 0; i < games.length; i++) {
                games[i] = i;
            }
        }
        return games;
    }

    /**
     * Next game from the bag, with the speed needle carried over from the last one.
     *
     * <p>Three things happen at a switch besides the deal. A combo still running is <b>carried</b>
     * and pays a bonus, so a switch is something to row through rather than a place to stop. Every
     * ordinary game is dealt a <b>wildcard</b>. And when the round's games are spent, the next deal
     * is the <b>boss round</b>: the game that scored most this round, come back, at double points,
     * with a health bar the size of a good round's scoring.
     */
    private void dealShuffle(float carrySpeed) {
        boolean wasBoss = shuffleBossRound;
        boolean carried = !shuffleLegs.isEmpty() && shuffleMultiplier() > 1;
        int carriedMult = shuffleMultiplier();
        // Capped: the streak itself is unbounded, so an uncapped 5-a-stroke carry would pay a
        // bigger jackpot at every switch than the games themselves score.
        int carryBonus = carried ? Math.min(shuffleStreak, 24) * 5 : 0;
        closeShuffleLeg();
        if (wasBoss) {
            finishShuffleRound();
        }

        boolean boss = shuffleRoundSize > 0 && shuffleDealtThisRound >= shuffleRoundSize;
        int pick;
        if (boss) {
            pick = bossShufflePick();
            shuffleBossRound = true;
            shuffleBossBeaten = false;
            // Scaled to the rower, not to a guess. A stroke at their typical watts scores ten,
            // doubled in the boss round, so a minute at their own rate is rate x 20 points before
            // the combo. 1.8x that means the boss needs the combo running, or real power: at 25 spm
            // over two minutes it is 1,800 HP against 1,000 points of flat typical rowing.
            double rate = Math.max(16, profile.typicalRate());
            int minutes = SHUFFLE_MINUTES[shuffleMinutesIndex];
            shuffleBossMaxHp = (int) (Math.round(minutes * rate * 20 * 1.8 / 10.0) * 10);
            shuffleBossHp = shuffleBossMaxHp;
            shuffleWildcard = ShuffleOverlayView.WILD_NONE;
        } else {
            pick = shuffleBag.next();
            shuffleDealtThisRound++;
            shuffleBossRound = false;
            rollShuffleWildcard();
        }
        shuffleCurrent = pick;
        shuffleLocked = false;
        shuffleLastStrokeMs = System.currentTimeMillis();
        if (carried) {
            shuffleScore += carryBonus;
        }
        GameView game = shuffleGame(pick);
        shuffleLeg = new ShuffleRecapView.Leg(SHUFFLE_TITLES[pick]);
        shuffleLeg.boss = boss;
        shuffleLeg.wildcard = wildcardName(shuffleWildcard);
        shuffleLeg.carried = carryBonus;
        if (carried) {
            shuffleLeg.points += carryBonus;
        }
        shuffleLeg.recordKey = SHUFFLE_RECORD_KEYS[pick];
        if (shuffleLeg.recordKey != null) {
            shuffleLeg.recordBefore = personalBests.has(shuffleLeg.recordKey)
                    ? personalBests.get(shuffleLeg.recordKey, 0f) : Float.NaN;
        }
        shuffleLegs.add(shuffleLeg);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        shuffleNextChip = chip("NEXT IN " + SHUFFLE_MINUTES[shuffleMinutesIndex] + ":00");
        row.addView(shuffleNextChip);
        shuffleScoreChip = chip(shuffleScoreText());
        shuffleScoreChip.setTextColor(0xFFB48CFF);
        row.addView(shuffleScoreChip);
        TextView deck = chip(deckChipText());
        shuffleDeckChip = deck;
        deck.setOnClickListener(v -> {
            cycleShuffleDeck();
            deck.setText(deckChipText());
            shuffleTick();
        });
        row.addView(deck);
        // Mystery: the next game is not named until the last three seconds of the countdown.
        TextView mystery = chip(shuffleMystery ? "MYSTERY ON" : "MYSTERY OFF");
        mystery.setTextColor(getColorCompat(shuffleMystery ? R.color.primary : R.color.text_primary));
        mystery.setOnClickListener(v -> {
            shuffleMystery = !shuffleMystery;
            personalBests.putString("shuffle.mystery", shuffleMystery ? "1" : "0");
            mystery.setText(shuffleMystery ? "MYSTERY ON" : "MYSTERY OFF");
            mystery.setTextColor(getColorCompat(
                    shuffleMystery ? R.color.primary : R.color.text_primary));
            shuffleTick();
        });
        row.addView(mystery);
        TextView lock = chip("LOCK");
        lock.setOnClickListener(v -> {
            shuffleLocked = !shuffleLocked;
            lock.setText(shuffleLocked ? "LOCKED IN" : "LOCK");
            lock.setTextColor(getColorCompat(shuffleLocked ? R.color.primary : R.color.text_primary));
            shuffleTick();
        });
        row.addView(lock);
        TextView veto = chip("VETO");
        veto.setTextColor(getColorCompat(R.color.bad));
        veto.setOnClickListener(v -> vetoShuffle());
        row.addView(veto);
        // The rower asked for "a toggle button force to the next game" - which SKIP already did,
        // but it sat sixth in a row of seven identical grey chips and was never found. Same call,
        // named for what it does and coloured so it reads as the action it is.
        TextView skip = chip("NEXT GAME  ▶");
        skip.setTypeface(Typeface.DEFAULT_BOLD);
        skip.setTextColor(getColorCompat(R.color.primary));
        skip.setOnClickListener(v -> skipShuffle());
        row.addView(skip);
        // A look at the instruments mid-shuffle. The game is held, not rebuilt, and the session
        // recorder carries straight on through both hops.
        TextView toGauges = chip("GAUGES");
        toGauges.setOnClickListener(v -> shuffleToGauges());
        row.addView(toGauges);
        TextView length = chip(SHUFFLE_MINUTES[shuffleMinutesIndex] + " MIN EACH");
        length.setOnClickListener(v -> {
            shuffleMinutesIndex = (shuffleMinutesIndex + 1) % SHUFFLE_MINUTES.length;
            length.setText(SHUFFLE_MINUTES[shuffleMinutesIndex] + " MIN EACH");
        });
        row.addView(length);
        shuffleSwitching = true;
        try {
            View screen = gameScreen("SHUFFLE  ·  " + SHUFFLE_TITLES[pick], game, row, shuffleOverlay);
            shuffleGameView = game;
            shuffleGameScreen = screen;
            shuffleGameTitle = "SHUFFLE  \u00b7  " + SHUFFLE_TITLES[pick];
            showGame(game, screen);
        } finally {
            shuffleSwitching = false;
        }
        shuffleActive = true;
        settleShuffleRecords();
        game.seedSpeed(carrySpeed);
        shuffleOverlay.setGame(game);
        shuffleOverlay.setBoss(boss, SHUFFLE_TITLES[pick], shuffleBossMaxHp);
        shuffleOverlay.setWildcard(shuffleWildcard, wildcardName(shuffleWildcard),
                wildcardDetail(shuffleWildcard));
        shuffleOverlay.announce(boss ? "BOSS  ·  " + SHUFFLE_TITLES[pick] : SHUFFLE_TITLES[pick],
                (boss ? "DOUBLE POINTS  ·  EMPTY THE BAR" : "DECK " + SHUFFLE_DECKS[shuffleDeck])
                        + "  ·  ROUND " + shuffleRoundNumber + "  ·  " + shuffleScore + " PTS SO FAR");
        if (carried) {
            shuffleOverlay.carry(carryBonus, carriedMult);
        }
        if (shuffleScoreChip != null) {
            shuffleScoreChip.setText(shuffleScoreText());
        }
    }

    private String deckChipText() {
        return "DECK " + SHUFFLE_DECKS[shuffleDeck];
    }

    private boolean gauntletUnlocked() {
        return "GAUNTLET".equals(personalBests.getString("shuffle.unlocked"));
    }

    /** Cycles the deck, stepping over the locked one until a full round has been finished. */
    private void cycleShuffleDeck() {
        for (int i = 0; i < SHUFFLE_DECKS.length; i++) {
            shuffleDeck = (shuffleDeck + 1) % SHUFFLE_DECKS.length;
            if (shuffleDeck != SHUFFLE_LOCKED_DECK || gauntletUnlocked()) {
                break;
            }
            toast("GAUNTLET is locked - finish a full round, boss and all, to unlock it");
        }
        applyShuffleDeck();
        personalBests.putString("shuffle.deck", SHUFFLE_DECKS[shuffleDeck]);
        // A new deck is a new round: its pool decides how many games the boss waits behind.
        shuffleRoundSize = Math.min(SHUFFLE_ROUND_GAMES, shuffleBag.poolSize());
        shuffleDealtThisRound = Math.min(shuffleDealtThisRound, shuffleRoundSize);
    }

    /**
     * A round is done: the boss has been played out. That unlocks the harder deck the first time,
     * and the next round starts from a fresh pool.
     */
    private void finishShuffleRound() {
        shuffleBossRound = false;
        shuffleRoundsDone++;
        shuffleRoundNumber++;
        shuffleDealtThisRound = 0;
        shuffleRoundSize = Math.min(SHUFFLE_ROUND_GAMES, shuffleBag.poolSize());
        shuffleOverlay.setBoss(false, "", 0);
        if (!gauntletUnlocked()) {
            personalBests.putString("shuffle.unlocked", "GAUNTLET");
            toast("Full round finished - the GAUNTLET deck is unlocked");
            if (shuffleDeckChip != null) {
                shuffleDeckChip.setText(deckChipText());
            }
        }
    }

    /** The boss is the game that scored most in the round just played - it comes back. */
    private int bossShufflePick() {
        int best = -1;
        int bestPoints = -1;
        int from = Math.max(0, shuffleLegs.size() - Math.max(1, shuffleDealtThisRound));
        for (int i = from; i < shuffleLegs.size(); i++) {
            ShuffleRecapView.Leg leg = shuffleLegs.get(i);
            if (leg.vetoed || leg.points <= bestPoints) {
                continue;
            }
            for (int g = 0; g < SHUFFLE_TITLES.length; g++) {
                if (SHUFFLE_TITLES[g].equals(leg.title)) {
                    best = g;
                    bestPoints = leg.points;
                }
            }
        }
        return best >= 0 ? best : shuffleBag.next();
    }

    /**
     * One wildcard per ordinary game. Rate cap and no-rest are tuned to the rower's own cadence,
     * not a constant: a cap at 27 spm is a joke for one rower and impossible for another.
     */
    private void rollShuffleWildcard() {
        double roll = Math.random();
        shuffleWildcard = roll < 0.45 ? ShuffleOverlayView.WILD_NONE
                : roll < 0.65 ? ShuffleOverlayView.WILD_DOUBLE
                : roll < 0.83 ? ShuffleOverlayView.WILD_RATE_CAP
                : ShuffleOverlayView.WILD_NO_REST;
        shuffleRateCap = (int) Math.round(Math.max(18, profile.typicalRate()) + 2);
    }

    private String wildcardName(int kind) {
        switch (kind) {
            case ShuffleOverlayView.WILD_DOUBLE:
                return "DOUBLE POINTS";
            case ShuffleOverlayView.WILD_RATE_CAP:
                return "RATE CAP " + shuffleRateCap;
            case ShuffleOverlayView.WILD_NO_REST:
                return "NO REST";
            default:
                return "";
        }
    }

    private String wildcardDetail(int kind) {
        switch (kind) {
            case ShuffleOverlayView.WILD_DOUBLE:
                return "every stroke scores twice";
            case ShuffleOverlayView.WILD_RATE_CAP:
                return "over " + shuffleRateCap + " spm halves the stroke";
            case ShuffleOverlayView.WILD_NO_REST:
                return "8 s idle costs points";
            default:
                return "";
        }
    }

    /** Re-deals from the chosen deck, keeping this shuffle's vetoes out of it. */
    private void applyShuffleDeck() {
        java.util.ArrayList<Integer> keep = new java.util.ArrayList<>();
        for (int g : shuffleDeckGames(shuffleDeck)) {
            if (!isShuffleVetoed(g)) {
                keep.add(g);
            }
        }
        if (keep.isEmpty()) {
            toast("Every game in that deck is vetoed - dealing from all games");
            for (int g : shuffleDeckGames(0)) {
                keep.add(g);
            }
        }
        int[] pool = new int[keep.size()];
        for (int i = 0; i < pool.length; i++) {
            pool[i] = keep.get(i);
        }
        shuffleBag.setPool(pool);
    }

    private boolean isShuffleVetoed(int game) {
        for (ShuffleRecapView.Leg leg : shuffleLegs) {
            if (leg.vetoed && leg.title.equals(SHUFFLE_TITLES[game])) {
                return true;
            }
        }
        return false;
    }

    /** Veto: this game leaves the shuffle for good and the next one is dealt now. */
    private void vetoShuffle() {
        if (!shuffleActive || currentGame == null || shuffleLeg == null) {
            return;
        }
        if (shuffleBag.poolSize() <= 1) {
            toast("It is the last game left in this deck - pick another deck first");
            return;
        }
        shuffleBag.remove(shuffleCurrent);
        shuffleLeg.vetoed = true;
        toast(SHUFFLE_TITLES[shuffleCurrent] + " vetoed for this shuffle");
        skipShuffle();
    }

    private void skipShuffle() {
        if (!shuffleActive || currentGame == null) {
            return;
        }
        shuffleAccumSeconds += currentGame.activeSeconds();
        dealShuffle(currentGame.boatSpeed());
    }

    /** Rowing-clock seconds until the switch, or -1 when locked in (no switch coming). */
    /**
     * Step off the shuffle onto the instruments without ending it. {@code shuffleSwitching} keeps
     * {@link #showScreen} from closing the shuffle and keeps {@link #startRecorder} on the same
     * recorder, so the row being logged does not break in two. The countdown holds while you are
     * here, because it is measured off the game's own rowing clock and there is no game in front.
     */
    private void shuffleToGauges() {
        if (!shuffleActive) {
            return;
        }
        shuffleSwitching = true;
        try {
            showInstruments();
        } finally {
            shuffleSwitching = false;
        }
        if (shuffleReturnChip != null) {
            shuffleReturnChip.setVisibility(View.VISIBLE);
        }
    }

    /** Back to the game that was running, the same instance, with its score and scene intact. */
    private void shuffleBackToGame() {
        if (!shuffleActive || shuffleGameView == null || shuffleGameScreen == null) {
            return;
        }
        if (shuffleReturnChip != null) {
            shuffleReturnChip.setVisibility(View.GONE);
        }
        shuffleSwitching = true;
        try {
            // Not showGame: that calls start(), which would zero the leg's clock, distance and
            // strokes. The first build of this hop did exactly that - the strip went 0:28 -> 0:07.
            showScreen(shuffleGameScreen);
            startRecorder(shuffleGameTitle);
            currentGame = shuffleGameView;
            currentGame.setDrag(coastDrag);
            currentGame.setProfile(profile);
            currentGame.setHeartRate(bleHeartRate);
            currentGame.resume();
        } finally {
            shuffleSwitching = false;
        }
    }

    private double shuffleSecondsLeft() {
        if (!shuffleActive || shuffleLocked || currentGame == null) {
            return -1;
        }
        return SHUFFLE_MINUTES[shuffleMinutesIndex] * 60.0 - currentGame.activeSeconds();
    }

    /**
     * What is coming. The boss round is announced as a boss whatever else is set, because it is the
     * one switch worth saving something for. In mystery mode the name is held back until the last
     * three seconds of the countdown, so the deal is a reveal.
     */
    private String shuffleUpcomingTitle() {
        if (shuffleRoundSize > 0 && shuffleDealtThisRound >= shuffleRoundSize && !shuffleBossRound) {
            return "THE BOSS";
        }
        double left = shuffleSecondsLeft();
        if (shuffleMystery && (left < 0 || left > 3.0)) {
            return "? ? ?";
        }
        int next = shuffleBag != null ? shuffleBag.peek() : -1;
        return next >= 0 ? SHUFFLE_TITLES[next] : "A SURPRISE";
    }

    private String shuffleScoreText() {
        int mult = shuffleMultiplier();
        return "SCORE " + shuffleScore + (mult > 1 ? "  x" + mult : "");
    }

    /** Combo: a run of strokes at the rower's own typical power lifts every point, up to x3. */
    private int shuffleMultiplier() {
        return 1 + Math.min(2, shuffleStreak / 8);
    }

    /** Once a second: the countdown, the switch, and the record for the longest shuffle. */
    private void shuffleTick() {
        if (!shuffleActive || currentGame == null || shuffleNextChip == null) {
            return;
        }
        double left = SHUFFLE_MINUTES[shuffleMinutesIndex] * 60.0 - currentGame.activeSeconds();
        if (shuffleLocked) {
            shuffleNextChip.setText("LOCKED  ·  " + PersonalBests.formatTime((float) currentGame.activeSeconds()));
        } else if (left <= 6) {
            shuffleNextChip.setText("NEXT: " + shuffleUpcomingTitle() + "  "
                    + Math.max(0, (int) Math.ceil(left)));
        } else {
            // Where this game sits in the round, so the boss at the end of it is never a surprise.
            String where = shuffleBossRound ? "  ·  BOSS"
                    : "  ·  R" + shuffleRoundNumber + " " + shuffleDealtThisRound + "/" + shuffleRoundSize;
            shuffleNextChip.setText("NEXT IN " + PersonalBests.formatTime((float) Math.max(0, left)) + where);
        }
        if (shuffleOverlay != null && !shuffleLocked && left <= 6) {
            shuffleOverlay.wake();
        }
        // NO REST: eight seconds without a stroke and the combo goes, then points start draining.
        if (shuffleWildcard == ShuffleOverlayView.WILD_NO_REST && shuffleScore > 0) {
            long idle = System.currentTimeMillis() - shuffleLastStrokeMs;
            if (idle > 8000) {
                shuffleStreak = 0;
                shuffleScore = Math.max(0, shuffleScore - 5);
                if (shuffleScoreChip != null) {
                    shuffleScoreChip.setText(shuffleScoreText());
                }
                if (shuffleOverlay != null) {
                    shuffleOverlay.wake();
                }
            }
        }
        double total = shuffleAccumSeconds + currentGame.activeSeconds();
        if (total >= 60) {
            personalBests.recordHighest("shuffle.minutes", (float) (total / 60.0));
        }
        if (left <= 0 && !shuffleLocked) {
            skipShuffle();
        }
    }

    /**
     * Scores the shuffle from the stroke counter: each stroke earns ten points at the rower's own
     * typical power (more above it, fewer below, capped at thirty), times the combo. The stroke's
     * power is the mean of every reading since the previous stroke - not the reading at the moment
     * the counter ticks, which lands about a second late when power has already collapsed.
     */
    private void shuffleScoreStatus(S4Protocol.Status status) {
        if (!shuffleActive || shuffleLeg == null || currentGame == null) {
            return;
        }
        if (shuffleLastStrokes < 0 || status.strokes < shuffleLastStrokes) {
            shuffleLastStrokes = status.strokes;   // first reading, or the monitor was reset
            shuffleWattSum = 0;
            shuffleWattSamples = 0;
            return;
        }
        shuffleWattSum += Math.max(0, status.watts);
        shuffleWattSamples++;
        int landed = status.strokes - shuffleLastStrokes;
        if (landed <= 0) {
            return;
        }
        shuffleLastStrokes = status.strokes;
        shuffleLastStrokeMs = System.currentTimeMillis();
        float power = (float) (shuffleWattSum / shuffleWattSamples);
        shuffleWattSum = 0;
        shuffleWattSamples = 0;
        double typical = Math.max(40, profile.typicalWatts());
        // The rate cap wildcard: over the cap and the stroke is worth half, and the combo goes.
        boolean overCap = shuffleWildcard == ShuffleOverlayView.WILD_RATE_CAP
                && status.strokeRatePrecise > shuffleRateCap;
        if (overCap) {
            shuffleStreak = 0;
        } else if (power >= typical * 0.95) {
            shuffleStreak++;
        } else if (power < typical * 0.85) {
            shuffleStreak = 0;
        }
        int mult = shuffleMultiplier();
        // Lumped reads (several strokes in one update) score as one: their power is one average.
        int base = (int) Math.max(0, Math.min(30, Math.round(10.0 * power / typical)));
        if (overCap) {
            base /= 2;
        }
        // The boss round and the double wildcard both double; they never stack, because the boss
        // round is not dealt a wildcard.
        int wildFactor = shuffleBossRound || shuffleWildcard == ShuffleOverlayView.WILD_DOUBLE ? 2 : 1;
        int points = base * mult * wildFactor;
        shuffleScore += points;
        shuffleLeg.points += points;
        if (shuffleBossRound && points > 0) {
            damageShuffleBoss(points);
        }
        shuffleLeg.strokes += landed;
        if (power > shuffleLeg.bestWatts) {
            shuffleLeg.bestWatts = power;
            shuffleLeg.bestAtSeconds = (float) currentGame.activeSeconds();
        }
        shuffleLeg.bestMultiplier = Math.max(shuffleLeg.bestMultiplier, mult);
        if (shuffleScoreChip != null) {
            shuffleScoreChip.setText(shuffleScoreText());
        }
        if (shuffleOverlay != null && points > 0) {
            shuffleOverlay.pop(points, mult);
        }
    }

    /**
     * The boss takes the points just scored. Beating it pays a bonus scaled to the round length,
     * banks a record, and leaves the bar empty for the rest of the round.
     */
    private void damageShuffleBoss(int points) {
        if (shuffleBossBeaten) {
            return;
        }
        shuffleBossHp = Math.max(0, shuffleBossHp - points);
        if (shuffleBossHp > 0) {
            shuffleOverlay.bossDamage(shuffleBossHp);
            return;
        }
        shuffleBossBeaten = true;
        shuffleBossesBeaten++;
        int bonus = BOSS_BONUS_PER_MINUTE * SHUFFLE_MINUTES[shuffleMinutesIndex];
        shuffleScore += bonus;
        if (shuffleLeg != null) {
            shuffleLeg.points += bonus;
            shuffleLeg.bossBeaten = true;
        }
        personalBests.recordHighest("shuffle.bosses", shuffleBossesBeaten);
        shuffleOverlay.bossDown(bonus);
    }

    /** Finishes the leg being played: its rowing time. Its record is settled after the game stops. */
    private void closeShuffleLeg() {
        if (shuffleLeg != null && currentGame != null) {
            shuffleLeg.seconds = (float) currentGame.activeSeconds();
        }
        shuffleLeg = null;
    }

    /**
     * Whether each finished leg's record fell while it was on. Run once its game has stopped,
     * because some games only save their records in onStop.
     */
    private void settleShuffleRecords() {
        for (ShuffleRecapView.Leg leg : shuffleLegs) {
            if (leg == shuffleLeg || leg.settled) {
                continue;
            }
            leg.settled = true;
            if (leg.recordKey != null && personalBests.has(leg.recordKey)) {
                float after = personalBests.get(leg.recordKey, 0f);
                if (Float.isNaN(leg.recordBefore) || after != leg.recordBefore) {
                    leg.record = recordName(leg.recordKey);
                }
            }
        }
    }

    /** The end of a shuffle: its games, their points and best moments, and the total. */
    private void showShuffleRecap() {
        shuffleRecapPending = false;
        settleShuffleRecords();
        java.util.ArrayList<ShuffleRecapView.Leg> played = new java.util.ArrayList<>();
        float seconds = 0;
        for (ShuffleRecapView.Leg leg : shuffleLegs) {
            seconds += leg.seconds;
            if (leg.strokes > 0 || leg.record != null) {
                played.add(leg);
            }
        }
        if (played.isEmpty()) {
            return;   // nothing rowed: stay on the home screen
        }
        boolean newBest = personalBests.recordHighest("shuffle.score", shuffleScore);
        ShuffleRecapView recap = new ShuffleRecapView(this);
        String rounds = shuffleRoundsDone > 0
                ? "  ·  " + shuffleRoundsDone + (shuffleRoundsDone == 1 ? " full round" : " full rounds")
                : "";
        String bosses = shuffleBossesBeaten > 0
                ? "  ·  " + shuffleBossesBeaten + (shuffleBossesBeaten == 1 ? " boss down" : " bosses down")
                : "";
        recap.setRecap(played, shuffleScore, newBest,
                played.size() + " games  ·  " + PersonalBests.formatTime(seconds) + " rowing  ·  deck "
                        + SHUFFLE_DECKS[shuffleDeck] + rounds + bosses);

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(getColorCompat(R.color.background));
        frame.addView(recap, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView back = chip("‹  HOME");
        back.setOnClickListener(v -> showHome());
        bar.addView(back);
        TextView again = chip("SHUFFLE AGAIN");
        again.setOnClickListener(v -> startShuffle());
        bar.addView(again);
        if (BuildConfig.SCREENSHOT_UPLOAD) {
            TextView send = chip("SEND TO LAPTOP");
            send.setOnClickListener(v -> captureScreenshot("shuffle-recap"));
            bar.addView(send);
        }
        frame.addView(bar, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        showScreen(frame);
    }

    /* ---------- progress, session art, help, sharing ---------- */

    /** Once a second: rowing time (only while strokes land) and metres to today's log. */
    private void logProgressSecond() {
        double total = journeyLifetime + journeySession;
        double metres = lastProgressMetres < 0 ? 0 : Math.max(0, total - lastProgressMetres);
        lastProgressMetres = total;
        boolean rowing = lastStatus != null && lastStatus.stillRowing;
        if (rowing || metres > 0) {
            progress.addRowing(RegattaGame.today(), rowing ? 1f : 0f, (float) Math.min(metres, 20));
        }
    }

    private void saveProgress() {
        if (personalBests != null) {
            personalBests.putString("progress", progress.encode());
        }
    }

    private void refreshProgress() {
        if (progressView == null) {
            return;
        }
        long today = RegattaGame.today();
        progressView.set(progress.totalXp(), progress.weekMinutes(today), progress.goalMinutes(), progress.streak(today));
        if (strengthTile != null) {
            strengthTile.set(computeStrength());
        }
        String last = continueTitle();
        continueChip.setText(last == null ? "CONTINUE" : "CONTINUE  " + last + "  \u25B6");
    }

    /** The card CONTINUE reopens: the last game played, if it still has a card (HEAD RACE is RACE now). */
    private String continueTitle() {
        String last = personalBests.getString("last.game");
        if ("HEAD RACE".equals(last)) {
            last = "RACE";
        }
        return last != null && cardActions.containsKey(last) ? last : null;
    }

    /* ---------- who is rowing: profiles, and the row history ---------- */

    /** The header chip: a dot in the rower's colour, then their name. */
    private void refreshProfileChip() {
        if (profileChip == null || profiles == null) {
            return;
        }
        RowerProfiles.Profile active = profiles.active();
        // The caret says it opens something: the rower asked for a way to switch and did not
        // know this chip was it.
        profileChip.setText("\u25CF  " + active.name.toUpperCase(Locale.US)
                + (profiles.count() > 1 ? "  \u25BE" : ""));
        profileChip.setTextColor(active.colour);
    }

    /**
     * Told by {@link RowerProfiles} after any change.
     *
     * <p>A rename or a recolour only repaints the chip. A genuine switch is the heavy path: the
     * rower who is leaving gets everything banked to the files still bound, and only then are the
     * records, the history, the progress and the learned envelope rebound.
     */
    private void onProfilesChanged(RowerProfiles store, RowerProfiles.Profile active) {
        if (active.id.equals(boundProfileId)) {
            refreshProfileChip();
            if (historyView != null) {
                historyView.setProfile(active.name, active.colour);
            }
            return;
        }
        saveLastSession();
        endSession(false);
        commitJourney();
        commitProfile(RowerProfile.MIN_MINUTES);
        saveMeasuredCalibration();
        saveProgress();
        bindProfile(active);
    }

    /** Points every per-rower store at {@code active} and repaints what shows them. */
    private void bindProfile(RowerProfiles.Profile active) {
        boundProfileId = active.id;
        personalBests = profiles.recordsFor(active.id);
        sessionLog = SessionLog.forProfile(this, profiles, active.id);
        // These three are stored inside the records file, so they follow it. Replaced rather than
        // decoded over the top: a profile with nothing saved must start empty, not inherit.
        profile = new RowerProfile();
        profile.decode(personalBests.getString("profile"));
        trueUpProfile();
        progress = new Progress();
        progress.decode(personalBests.getString("progress"));
        loadCalibration();

        journeyLifetime = personalBests.get("journey.total", 0f);
        journeyBase = -1;
        journeySession = 0;
        lastProgressMetres = -1;
        sessionFirstStrokeMs = 0;
        sessionStartMetres = -1;
        sessionWattSum = 0;
        sessionWattSamples = 0;
        sessionStrokes.clear();
        lastArtStroke = null;
        sessionArtShown = false;
        recorder = null;
        // It captured the old rower's records when it was built, and it is kept for the life of
        // the app; drop it so the next visit builds one bound to this rower.
        coastFlight = null;
        space = null;

        // A game built for the last rower still holds their records object, so never leave one on
        // screen across a switch. The picker is opened from home, so this is a guard, not a jolt.
        if (homeScreen != null && screenHost != null && screenHost.getChildCount() > 0
                && screenHost.getChildAt(0) != homeScreen) {
            showHome();
        }
        refreshProfileChip();
        refreshPersonalBests();
        refreshProgress();
        if (lastSessionCard != null) {
            lastSessionCard.setText(lastSessionText());
        }
        if (historyView != null) {
            historyView.setProfile(active.name, active.colour);
            historyView.setLog(sessionLog);
        }
        log("Rowing as " + active.name);
    }

    /**
     * Tap the name on the home header: one big tile per rower - tap yours and row - with add,
     * rename and delete underneath. Read from the seat, so names are large and the whole tile is
     * the target.
     */
    private void showProfilePicker() {
        final java.util.List<RowerProfiles.Profile> all = profiles.list();
        final RowerProfiles.Profile active = profiles.active();
        final RowerProfiles.Profile primary = profiles.get(profiles.primaryId());
        final AlertDialog[] box = new AlertDialog[1];

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(28), dp(22), dp(28), dp(18));
        root.setBackgroundColor(getColorCompat(R.color.surface));

        TextView title = new TextView(this);
        title.setText("WHO IS ROWING?");
        title.setTextSize(26);
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        title.setTextColor(getColorCompat(R.color.text_primary));
        root.addView(title);
        if (primary != null && all.size() > 1) {
            TextView hint = new TextView(this);
            hint.setText("Tap your name. WAKE starts as " + primary.name + " every time it opens; "
                    + primary.name + "'s rows are the health log.");
            hint.setTextSize(15);
            hint.setTextColor(getColorCompat(R.color.text_secondary));
            hint.setPadding(0, dp(6), 0, 0);
            root.addView(hint);
        }

        final int perRow = 4;
        LinearLayout row = null;
        for (int i = 0; i < all.size(); i++) {
            final RowerProfiles.Profile p = all.get(i);
            if (i % perRow == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rp.topMargin = dp(18);
                root.addView(row, rp);
            }
            View tile = rowerTile(p, p.id.equals(active.id), profiles.isPrimary(p.id) && all.size() > 1);
            tile.setOnClickListener(v -> {
                box[0].dismiss();
                if (!p.id.equals(profiles.activeId())) {
                    profiles.setActive(p.id);
                    toast("Rowing as " + p.name);
                }
            });
            row.addView(tile, tileParams());
        }
        // Keep the last row's tiles the same width as the rest.
        for (int i = all.size(); i % perRow != 0; i++) {
            row.addView(new View(this), tileParams());
        }

        LinearLayout manage = new LinearLayout(this);
        manage.setOrientation(LinearLayout.HORIZONTAL);
        manage.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mp.topMargin = dp(22);
        root.addView(manage, mp);
        if (profiles.count() < MAX_PROFILES) {
            TextView add = chip("+ ADD ROWER");
            add.setOnClickListener(v -> {
                box[0].dismiss();
                askProfileName("Add rower", "", name -> profiles.createAndActivate(name));
            });
            manage.addView(add);
        }
        TextView rename = chip("RENAME " + active.name.toUpperCase(Locale.US));
        rename.setOnClickListener(v -> {
            box[0].dismiss();
            askProfileName("Rename rower", active.name, name -> profiles.rename(active.id, name));
        });
        manage.addView(rename);
        // Never the primary profile - its files are the original ones - and never the last rower.
        if (!profiles.isPrimary(active.id) && profiles.count() > 1) {
            TextView delete = chip("DELETE " + active.name.toUpperCase(Locale.US));
            delete.setTextColor(getColorCompat(R.color.bad));
            delete.setOnClickListener(v -> {
                box[0].dismiss();
                confirmDeleteProfile(active);
            });
            manage.addView(delete);
        }
        manage.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView close = chip("CLOSE");
        close.setOnClickListener(v -> box[0].dismiss());
        manage.addView(close);

        box[0] = new AlertDialog.Builder(this).setView(root).create();
        box[0].show();
        if (box[0].getWindow() != null) {
            int width = Math.min(Math.round(getResources().getDisplayMetrics().widthPixels * 0.82f), dp(1240));
            box[0].getWindow().setLayout(width, LinearLayout.LayoutParams.WRAP_CONTENT);
        }
    }

    private LinearLayout.LayoutParams tileParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(210), 1f);
        lp.leftMargin = dp(8);
        lp.rightMargin = dp(8);
        return lp;
    }

    /** One rower: a big disc in their colour with their initials, the name, and a tag. */
    private View rowerTile(RowerProfiles.Profile p, boolean isActive, boolean healthLog) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(8), dp(10), dp(8), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(getColorCompat(R.color.surface_alt));
        bg.setCornerRadius(dp(14));
        bg.setStroke(isActive ? dp(4) : dp(1), isActive ? p.colour : getColorCompat(R.color.line));
        tile.setBackground(bg);

        TextView disc = new TextView(this);
        disc.setText(p.initials());
        disc.setGravity(Gravity.CENTER);
        disc.setTextSize(40);
        disc.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        disc.setTextColor(0xFF0A0E14);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(p.colour);
        disc.setBackground(dot);
        tile.addView(disc, new LinearLayout.LayoutParams(dp(104), dp(104)));

        TextView name = new TextView(this);
        name.setText(p.name.toUpperCase(Locale.US));
        name.setGravity(Gravity.CENTER);
        name.setTextSize(24);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        name.setTextColor(getColorCompat(R.color.text_primary));
        name.setPadding(0, dp(10), 0, 0);
        tile.addView(name);

        TextView tag = new TextView(this);
        tag.setGravity(Gravity.CENTER);
        tag.setTextSize(13);
        tag.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        if (isActive) {
            tag.setText(healthLog ? "ROWING NOW \u00B7 HEALTH LOG" : "ROWING NOW");
            tag.setTextColor(p.colour);
        } else {
            tag.setText(healthLog ? "HEALTH LOG" : " ");
            tag.setTextColor(getColorCompat(R.color.text_faint));
        }
        tile.addView(tag);
        return tile;
    }

    /** What to do with a typed name. */
    private interface NameAction {
        void run(String name);
    }

    private void askProfileName(String title, String initial, NameAction action) {
        EditText input = new EditText(this);
        input.setHint("Rower name");
        input.setText(initial);
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(input)
                .setNegativeButton("Cancel", (d, w) -> d.dismiss())
                .setPositiveButton("Save", (d, w) -> {
                    String typed = input.getText().toString().trim();
                    if (typed.isEmpty()) {
                        toast("A rower needs a name");
                        return;
                    }
                    action.run(typed);
                })
                .show();
    }

    private void confirmDeleteProfile(RowerProfiles.Profile victim) {
        new AlertDialog.Builder(this)
                .setTitle("Delete " + victim.name + "?")
                .setMessage("Their records and row history on this tablet go with them. "
                        + "This cannot be undone.")
                .setNegativeButton("Cancel", (d, w) -> d.dismiss())
                .setPositiveButton("Delete", (d, w) -> {
                    if (profiles.delete(victim.id)) {
                        toast(victim.name + " deleted");
                    } else {
                        toast("That rower cannot be deleted");
                    }
                })
                .show();
    }

    /**
     * The rower whose files are bound, which is not always the active one: during a switch the
     * active profile has already changed while the outgoing rower's stores are still in hand.
     */
    private RowerProfiles.Profile boundProfile() {
        RowerProfiles.Profile p = profiles.get(boundProfileId);
        return p != null ? p : profiles.active();
    }

    /* ---------- STRONGER: typical power now against the first month ---------- */

    /**
     * The comparison, from this profile's own history on the tablet - works with the laptop off.
     * Demo-rower rows and rows logged with an unset clock are left out; the rest of the rules are in
     * {@link StrengthStats}.
     */
    private StrengthStats.Result computeStrength() {
        java.util.List<StrengthStats.Row> rows = new java.util.ArrayList<>();
        if (sessionLog != null) {
            for (SessionLog.Session s : sessionLog.list()) {
                if (s.undated) {
                    continue;
                }
                rows.add(new StrengthStats.Row(s.startedAt, s.durationSeconds, s.metres, s.avgWatts,
                        s.avgSplit, s.wattsSeries, s.seriesBucketSeconds, s.simulated));
            }
        }
        return StrengthStats.compute(rows, System.currentTimeMillis(), java.util.TimeZone.getDefault());
    }

    /**
     * Rows for a layout preview only ({@code --es screen STRENGTH_SAMPLE}): about four months of
     * rowing that improves, never stored, and the screen says SAMPLE DATA in large type.
     */
    private static StrengthStats.Result sampleStrength() {
        java.util.Random rnd = new java.util.Random(7);
        java.util.List<StrengthStats.Row> rows = new java.util.ArrayList<>();
        long now = System.currentTimeMillis();
        long day = StrengthStats.DAY_MS;
        for (int d = 120; d >= 0; d--) {
            if (rnd.nextFloat() > 0.42f) {
                continue;
            }
            int minutes = rnd.nextFloat() < 0.15f ? 2 : 8 + rnd.nextInt(28);
            float watts = (float) (124 + (120 - d) * 0.11 + rnd.nextGaussian() * 6);
            double speed = Math.cbrt(watts / 2.26);   // 129 W at 3.85 m/s, this machine's envelope
            int[] series = new int[minutes * 2];
            for (int i = 0; i < series.length; i++) {
                series[i] = Math.round(watts + (float) rnd.nextGaussian() * 9f);
            }
            rows.add(new StrengthStats.Row(now - d * day - 3600000L, minutes * 60,
                    (float) (speed * minutes * 60), watts, (float) (500 / speed), series, 30, false));
        }
        return StrengthStats.compute(rows, now, java.util.TimeZone.getDefault());
    }

    private void showStrength(boolean sample) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(12), dp(18), dp(4));
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = new TextView(this);
        back.setText("\u2039  HOME");
        back.setTextSize(18);
        back.setTypeface(Typeface.DEFAULT_BOLD);
        back.setPadding(dp(4), dp(8), dp(18), dp(8));
        back.setTextColor(getColorCompat(R.color.text_secondary));
        back.setOnClickListener(v -> showHome());
        header.addView(back);
        TextView t = new TextView(this);
        t.setText("STRONGER");
        t.setTextSize(26);
        t.setLetterSpacing(0.14f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(getColorCompat(R.color.primary));
        header.addView(t);
        TextView who = new TextView(this);
        RowerProfiles.Profile active = profiles.active();
        who.setText("   " + active.name.toUpperCase(Locale.US) + "  \u00B7  your rows on this tablet");
        who.setTextSize(18);
        who.setTextColor(getColorCompat(R.color.text_faint));
        header.addView(who);
        root.addView(header);

        StrengthView view = new StrengthView(this);
        view.setResult(sample ? sampleStrength() : computeStrength(), java.util.TimeZone.getDefault(), sample);
        root.addView(view, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        showScreen(root);
    }

    /** Totals, a heatmap, distance and split charts, and every row this profile has done. */
    private void showHistory() {
        if (historyView == null) {
            historyView = new HistoryView(this);
            historyView.setOnBackListener(this::showHome);
        }
        RowerProfiles.Profile active = profiles.active();
        historyView.setProfile(active.name, active.colour);
        historyView.setLog(sessionLog);
        showScreen(historyView);
    }

    /* ---------- session recording ---------- */

    /**
     * Starts collecting a row for the screen being opened.
     *
     * <p>SHUFFLE is one session, not one per game: while it is switching the recorder is only
     * renamed, so a twenty-minute shuffle lands in the history as a single twenty-minute row.
     */
    /**
     * A screen has come to the front. It no longer starts or ends a row - the session does that -
     * it only names one: the running session adds it to its list, and if none is running it is what
     * the next one will be called after.
     */
    private void startRecorder(String title) {
        String name = sessionGameName(title);
        pendingSessionGame = name;
        if (sessionActive && recorder != null) {
            recorder.addGame(name);
        }
    }

    /** "SHUFFLE  ·  CANYON" is one SHUFFLE session, not a new game at every deal. */
    private static String sessionGameName(String title) {
        if (title == null || title.isEmpty()) {
            return "ROW";
        }
        return title.startsWith("SHUFFLE") ? "SHUFFLE" : title;
    }

    /** START SESSION, or the first stroke with no session running. */
    private void startSession() {
        if (sessionActive) {
            return;
        }
        commitRecorder();
        recorder = new SessionLog.Recorder(pendingSessionGame);
        if (demoRower != null) {
            recorder.markSimulated();
        }
        recorderSeconds = 0f;
        recorderTickMs = 0L;
        recorderMetresBase = -1;
        recorderStrokesBase = -1;
        recorderJoulesBase = -1;
        sessionActive = true;
        sessionLastStrokeMs = System.currentTimeMillis();
        publishSimpleEvent("session-started", true);
        refreshSessionChips(true);
    }

    /**
     * Closes the session: it goes into history (the recorder drops anything under 30 s or without
     * a stroke), the strip returns to zero, and - when the rower pressed END - a card says what the
     * session was. Leaving the app, switching rower and the idle timeout end it silently.
     */
    private void endSession(boolean byRower) {
        if (!sessionActive) {
            return;
        }
        sessionActive = false;
        SessionLog.Recorder r = recorder;
        float seconds = r == null ? 0f : r.seconds();
        float metres = r == null ? 0f : r.metres();
        int strokes = r == null ? 0 : r.strokes();
        float watts = r == null ? 0f : r.averageWatts();
        java.util.List<String> games = r == null ? new java.util.ArrayList<String>() : r.games();
        if (metres >= 20f) {
            personalBests.putString("last.session", String.format(Locale.US, "%d|%d|%d",
                    Math.round(metres), Math.round(seconds), Math.round(watts)));
            if (lastSessionCard != null) {
                lastSessionCard.setText(lastSessionText());
            }
        }
        commitRecorder();
        publishSimpleEvent("session-ended", true);
        publishPulseTrace(strokes);
        refreshSessionChips(true);
        if (gameStrip != null) {
            gameStrip.setSession(0, 0);
            gameStrip.setClock(0, false, false);
        }
        if (byRower) {
            showSessionSummary(seconds, metres, strokes, watts, games);
        }
    }

    private void confirmEndSession() {
        if (!sessionActive) {
            return;
        }
        float metres = recorder == null ? 0f : recorder.metres();
        float seconds = recorder == null ? 0f : recorder.seconds();
        // 3.29: the rower ended two sessions 15 s after starting them and then asked what END
        // SESSION and HOME each do. Say it here, where the question comes up.
        new AlertDialog.Builder(this)
                .setTitle("Finished rowing for now?")
                .setMessage(String.format(Locale.US, "This session: %,d m in %s.\n\n"
                                + "Ending it saves the whole session to HISTORY and resets the "
                                + "clock.\n\nWant a different game instead? Tap KEEP ROWING, then "
                                + "HOME - the session keeps running across every game you pick.",
                        Math.round(metres), PersonalBests.formatTime(seconds)))
                .setPositiveButton("End & save", (d, w) -> endSession(true))
                .setNegativeButton("Keep rowing", (d, w) -> d.dismiss())
                .show();
    }

    private void showSessionSummary(float seconds, float metres, int strokes, float watts,
                                    java.util.List<String> games) {
        StringBuilder msg = new StringBuilder();
        if (seconds < SessionLog.MIN_SECONDS || strokes == 0) {
            msg.append("Under 30 seconds of rowing, so nothing was saved to history.");
        } else {
            float split = metres > 1f ? seconds * 500f / metres : 0f;
            msg.append(String.format(Locale.US, "%,d m in %s", Math.round(metres),
                    PersonalBests.formatTime(seconds)));
            msg.append('\n');
            msg.append(split > 0 ? PersonalBests.formatPace(split) : "--:--")
                    .append(" /500 average  ·  ").append(Math.round(watts)).append(" W  ·  ")
                    .append(strokes).append(" strokes");
            if (!games.isEmpty()) {
                msg.append("\n\n");
                for (int i = 0; i < games.size(); i++) {
                    msg.append(i == 0 ? "" : "  ·  ").append(games.get(i));
                }
            }
            // One honest line against the rower's own baseline, when there is one to compare with.
            if (demoRower == null) {
                String strength = StrengthStats.sessionLine(watts, Math.round(seconds),
                        computeStrength(), java.util.TimeZone.getDefault());
                if (strength != null) {
                    msg.append("\n\n").append(strength);
                }
            }
            msg.append("\n\nSaved to history.");
        }
        new AlertDialog.Builder(this)
                .setTitle("Session complete")
                .setMessage(msg.toString())
                .setPositiveButton("Done", (d, w) -> d.dismiss())
                .setNeutralButton("History", (d, w) -> showHistory())
                .show();
    }

    /**
     * The home screen's live session bar (3.29). Shown only while a session runs, so the home
     * itself says that going home did not end anything - the question the rower actually asked.
     */
    private View buildSessionBanner() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), dp(6), dp(6), dp(6));
        bar.setBackgroundColor(0xFF12302B);
        TextView text = new TextView(this);
        text.setTextSize(15);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextColor(getColorCompat(R.color.primary));
        bar.addView(text, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView end = chip("■  END & SAVE");
        end.setTextSize(14);
        end.setTextColor(getColorCompat(R.color.warn));
        end.setOnClickListener(v -> confirmEndSession());
        bar.addView(end);
        sessionBanner = bar;
        sessionBannerText = text;
        sessionBannerSecond = Integer.MIN_VALUE;
        refreshSessionBanner();
        return bar;
    }

    private void refreshSessionBanner() {
        if (sessionBanner == null) {
            return;
        }
        if (!sessionActive || recorder == null) {
            sessionBanner.setVisibility(View.GONE);
            sessionBannerSecond = Integer.MIN_VALUE;
            return;
        }
        int second = (int) recorder.seconds();
        if (second == sessionBannerSecond && sessionBanner.getVisibility() == View.VISIBLE) {
            return;
        }
        sessionBannerSecond = second;
        sessionBanner.setVisibility(View.VISIBLE);
        int games = recorder.games().size();
        // With a household on the tablet, say whose row this is - it is filed under them.
        String who = profiles != null && profiles.count() > 1
                ? boundProfile().name.toUpperCase(Locale.US) + "'S SESSION" : "SESSION RUNNING";
        sessionBannerText.setText(String.format(Locale.US,
                "●  %s   %s  ·  %,d m  ·  %d %s   —   pick any game, it keeps counting",
                who, PersonalBests.formatTime(recorder.seconds()), Math.round(recorder.metres()),
                games, games == 1 ? "game" : "games"));
    }

    /** One session button, styled for the state it shows. */
    private TextView sessionChip() {
        TextView c = chip("");
        c.setOnClickListener(v -> {
            if (sessionActive) {
                confirmEndSession();
            } else {
                startSession();
            }
        });
        styleSessionChip(c, sessionLabel());
        return c;
    }

    private String sessionLabel() {
        if (!sessionActive) {
            return "▶  START SESSION";
        }
        float secs = recorder == null ? 0f : recorder.seconds();
        // A status, not a command: "■ END SESSION" was being pressed to leave a game.
        return "●  SESSION " + PersonalBests.formatTime(secs) + "  ·  END";
    }

    private void styleSessionChip(TextView c, String label) {
        c.setText(label);
        c.setTextColor(getColorCompat(sessionActive ? R.color.warn : R.color.primary));
    }

    /**
     * Repaints every session button. Called each UI tick, so it only touches the views when the
     * label actually changes - once a second while a session runs, never while idle.
     */
    private void refreshSessionChips(boolean force) {
        int second = sessionActive && recorder != null ? (int) recorder.seconds() : -1;
        if (!force && second == sessionChipSecond) {
            return;
        }
        sessionChipSecond = second;
        String label = sessionLabel();
        if (homeSessionChip != null) {
            styleSessionChip(homeSessionChip, label);
            // While a session runs the home's session bar says it (and carries END & SAVE).
            homeSessionChip.setVisibility(sessionActive ? View.GONE : View.VISIBLE);
        }
        if (gaugesSessionChip != null) {
            styleSessionChip(gaugesSessionChip, label);
        }
        if (gameSessionChip != null) {
            styleSessionChip(gameSessionChip, label);
        }
        refreshSessionBanner();
    }

    /**
     * One update per status tick. Everything is handed over relative to where this recorder
     * started, so a screen opened an hour into a session still logs only its own row.
     *
     * <p>The clock is counted here rather than read off a game, because SHUFFLE replaces the game
     * under the recorder and a game's own clock restarts at each switch.
     */
    private void feedRecorder(S4Protocol.Status status) {
        long now = System.currentTimeMillis();
        // A stroke landing is what begins a session nobody started, and its absence for ten
        // minutes is what ends one nobody ended. The first reading only sets the baseline, so the
        // stale counter at launch can never look like a stroke.
        //
        // But the protocol reports 0 until the counter has actually been read (and again after a
        // port reopen), so the first real read jumps 0 -> the monitor's lifetime count. Measured
        // 2026-12-06: three of the tablet's five sessions that day began on 0 -> 366 with the
        // flywheel still - a SESSION RUNNING banner nobody asked for. From 0, a real stroke is +1
        // (+2 on a slow poll); a bigger jump is that first read, a new baseline, not a stroke.
        boolean reread = sessionLastStrokeCount == 0 && status.strokes > MAX_STROKES_FROM_ZERO;
        boolean stroked = !reread && sessionLastStrokeCount >= 0 && status.strokes > sessionLastStrokeCount;
        if (reread && sessionActive && recorder != null && recorderStrokesBase >= 0) {
            // A session already running (START pressed before the first read, or a reopen
            // mid-row) keeps the strokes it has logged and counts on from the real figure.
            recorderStrokesBase = status.strokes - recorder.strokes();
        }
        if (status.strokes >= 0) {
            sessionLastStrokeCount = status.strokes;
        }
        boolean autoStarted = false;
        if (stroked) {
            sessionLastStrokeMs = now;
            if (!sessionActive) {
                startSession();
                autoStarted = true;
            }
        }
        if (sessionActive && now - sessionLastStrokeMs > SESSION_IDLE_END_MS) {
            endSession(false);
        }
        if (recorder == null || !sessionActive) {
            return;
        }
        float dt = recorderTickMs == 0L ? 0f : (now - recorderTickMs) / 1000f;
        recorderTickMs = now;
        if (dt < 0f || dt > 5f) {
            dt = 0f;
        }
        if (status.stillRowing) {
            recorderSeconds += dt;
        }
        double metres = sessionMetres();
        double joules = status.meter.workJoules;
        if (recorderMetresBase < 0) {
            recorderMetresBase = metres;
            // A session begun by a stroke counts that stroke; one begun by the button counts from
            // the next. Distance has no such step - the 057 register lags the catch anyway.
            recorderStrokesBase = autoStarted ? Math.max(0, status.strokes - 1) : status.strokes;
            recorderJoulesBase = joules;
        }
        // The monitor's counters can be reset under us; re-base rather than log a negative.
        if (status.strokes < recorderStrokesBase) {
            recorderStrokesBase = status.strokes;
        }
        if (joules < recorderJoulesBase) {
            recorderJoulesBase = joules;
        }
        recorder.update(recorderSeconds, (float) Math.max(0, metres - recorderMetresBase),
                status.watts, status.strokes - recorderStrokesBase,
                Math.max(0, joules - recorderJoulesBase));
    }

    /**
     * Stores the row, if there is one worth storing - the Recorder drops anything under 30 s or
     * without a stroke. Then the laptop gets it, if the laptop is there.
     */
    private void commitRecorder() {
        if (recorder == null || sessionLog == null) {
            return;
        }
        if (demoRower != null) {
            // The demo rower's rows stay in history for the emulator's screens, flagged, and are
            // never evidence of strength (StrengthStats skips them).
            recorder.markSimulated();
        }
        SessionLog.Session session = recorder.commit(sessionLog);
        recorder = null;
        recorderMetresBase = -1;
        if (session == null) {
            return;
        }
        if (historyView != null) {
            historyView.refresh();
        }
        postSession(session);
        backupToLaptop(false);
        syncGist("row");
    }

    /* ---------- the agent link, straight from the tablet (3.30) ---------- */

    /**
     * Refreshes the gist if the tablet holds the token; otherwise asks the laptop whether the rower
     * has sent one over (a quiet 404 every other time). Never for the demo rower or an emulator.
     */
    private void syncGist(String reason) {
        if (gistSync == null || demoRower != null || !GistSync.allowed() || profiles == null) {
            return;
        }
        if (gistSync.configured()) {
            gistSync.pushSoon(reason, gistRows(), serverUrl);
        } else {
            gistSync.collectFromLaptop(serverUrl, gistRows());
        }
    }

    /** The primary rower's log - the gist is theirs, whoever happens to be rowing. */
    private GistSync.RowSource gistRows() {
        final android.content.Context app = getApplicationContext();
        final RowerProfiles who = profiles;
        final String id = profiles.primaryId();
        return new GistSync.RowSource() {
            @Override
            public java.util.List<SessionLog.Session> sessions() {
                return SessionLog.forProfile(app, who, id).list();
            }

            @Override
            public String profileId() {
                return id;
            }
        };
    }

    /* ---------- backup to the laptop ---------- */

    /** One finished row to the dashboard, appended to that profile's history file. */
    private void postSession(SessionLog.Session session) {
        // Never from the demo rower (3.26.0). An emulator left running on the demo for twelve days
        // posted 274 fake rows and 31 backups under the "rower" profile, and the laptop keeps only
        // 30 backups a rower - so it evicted every real backup the tablet had made. A Restore from
        // Laptop would then have overwritten real records with simulated ones.
        if (demoRower != null) {
            return;
        }
        final String base = serverUrl;
        if (TextUtils.isEmpty(base) || profiles == null) {
            return;
        }
        final String body;
        try {
            JSONObject payload = new JSONObject();
            payload.put("profile", boundProfile().id);
            payload.put("at", session.startedAt);
            payload.put("game", session.game);
            payload.put("meters", Math.round(session.metres));
            payload.put("seconds", session.durationSeconds);
            payload.put("splitSeconds", session.avgSplit);
            payload.put("avgWatts", Math.round(session.avgWatts));
            payload.put("strokes", session.strokes);
            payload.put("spm", session.strokeRate());
            payload.put("peakWatts", Math.round(session.peakWatts));
            payload.put("joules", Math.round(session.joules));
            payload.put("calories", Math.round(session.calories()));
            body = payload.toString();
        } catch (JSONException e) {
            setUploadStatus("History post failed: " + e.getMessage());
            return;
        }
        new Thread(() -> postJson(base + "/api/history", body), "wake-history").start();
    }

    /**
     * The whole store - profiles, this rower's records, their progress and every logged row - to
     * the laptop, so an app update or a new tablet does not lose a year of rowing.
     *
     * <p>Rate-limited and never on a frame or a stroke: called when a row is committed and on exit,
     * plus the drawer's button. Failure is silent by design; the laptop is usually off.
     */
    private void backupToLaptop(boolean force) {
        // Never from the demo rower (3.26.0). An emulator left running on the demo for twelve days
        // posted 274 fake rows and 31 backups under the "rower" profile, and the laptop keeps only
        // 30 backups a rower - so it evicted every real backup the tablet had made. A Restore from
        // Laptop would then have overwritten real records with simulated ones.
        if (demoRower != null) {
            return;
        }
        if (profiles == null || sessionLog == null) {
            return;
        }
        final String base = serverUrl;
        if (TextUtils.isEmpty(base)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!force && now - lastBackupMs < BACKUP_MIN_GAP_MS) {
            return;
        }
        lastBackupMs = now;
        // Everything the blob reads is a preferences file or a synchronized store, so it is built
        // on the posting thread: a full log is a few hundred KB and has no business on the UI one.
        final PersonalBests records = personalBests;
        final SessionLog log = sessionLog;
        final Progress prog = progress;
        // Read here, not on the thread: the three stores above are this rower's, and a switch in
        // between must not file them under the next rower's name.
        final RowerProfiles.Profile who = boundProfile();
        new Thread(() -> {
            String body = backupJson(who, records, log, prog);
            if (body != null) {
                postJson(base + "/api/backup", body);
            }
        }, "wake-backup").start();
    }

    /** The backup blob. Null if it could not be built. */
    private String backupJson(RowerProfiles.Profile active, PersonalBests records, SessionLog log,
                              Progress prog) {
        try {
            String primaryId = profiles.primaryId();
            JSONObject root = new JSONObject();
            root.put("profile", active.id);
            root.put("profileName", active.name);
            root.put("appVersion", BuildConfig.VERSION_NAME);
            root.put("savedAt", System.currentTimeMillis());

            JSONArray list = new JSONArray();
            java.util.List<RowerProfiles.Profile> all = profiles.list();
            for (int i = 0; i < all.size(); i++) {
                RowerProfiles.Profile p = all.get(i);
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("name", p.name);
                o.put("colour", p.colour);
                o.put("createdAt", p.createdAt);
                o.put("active", p.id.equals(active.id));
                o.put("primary", p.id.equals(primaryId));
                list.put(o);
            }
            root.put("profiles", list);

            JSONObject stored = new JSONObject();
            for (java.util.Map.Entry<String, ?> e : records.all().entrySet()) {
                Object raw = e.getValue();
                if (raw instanceof Float) {
                    float f = (Float) raw;
                    // JSONObject.put refuses NaN and infinity, and would fail the whole backup.
                    if (Float.isNaN(f) || Float.isInfinite(f)) {
                        continue;
                    }
                    stored.put(e.getKey(), (double) f);
                } else if (raw != null) {
                    stored.put(e.getKey(), String.valueOf(raw));
                }
            }
            root.put("records", stored);
            root.put("progress", prog.encode());

            // The log's own export, unwrapped: the dashboard counts blob.sessions, and a restore
            // reads this same shape straight back through SessionLog.importJson.
            JSONObject exported = new JSONObject(log.exportJson());
            JSONArray sessions = exported.optJSONArray("sessions");
            root.put("sessions", sessions == null ? new JSONArray() : sessions);
            root.put("logVersion", exported.optInt("version"));
            return root.toString();
        } catch (JSONException e) {
            setUploadStatus("Backup failed: " + e.getMessage());
            return null;
        }
    }

    /** Restore is destructive enough to ask first - it adds rows this tablet has never seen. */
    private void confirmRestore() {
        if (profiles == null) {
            return;
        }
        final RowerProfiles.Profile active = profiles.active();
        if (TextUtils.isEmpty(serverUrl)) {
            toast("Restoring reads the laptop dashboard - start it first");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Restore " + active.name + "?")
                .setMessage("Reads the newest backup for " + active.name + " from the laptop and "
                        + "merges its rows into this tablet's history. Rows already here are kept, "
                        + "and records are not touched.")
                .setNegativeButton("Cancel", (d, w) -> d.dismiss())
                .setPositiveButton("Restore", (d, w) -> restoreFromLaptop(active))
                .show();
    }

    private void restoreFromLaptop(RowerProfiles.Profile who) {
        final String base = serverUrl;
        final String id = who.id;
        final SessionLog log = sessionLog;
        new Thread(() -> {
            try {
                String text = httpGet(base + "/api/backup?profile=" + id);
                int added = log.importJson(text, false);
                runOnUiThread(() -> {
                    if (added < 0) {
                        toast("That backup could not be read");
                        return;
                    }
                    toast("Restored " + added + " row" + (added == 1 ? "" : "s") + " for " + who.name);
                    if (historyView != null && log == sessionLog) {
                        historyView.refresh();
                    }
                });
            } catch (IOException e) {
                runOnUiThread(() -> toast("Could not reach the laptop: " + e.getMessage()));
            }
        }, "wake-restore").start();
    }

    /** The finished session as a poster: one spoke per stroke. */
    private void showSessionArt() {
        if (sessionStrokes.size() < 10) {
            toast("Row a session first - the art is drawn from your strokes");
            return;
        }
        int n = sessionStrokes.size();
        float[] power = new float[n];
        float[] rate = new float[n];
        for (int i = 0; i < n; i++) {
            power[i] = sessionStrokes.get(i)[0];
            rate[i] = sessionStrokes.get(i)[1];
        }
        float seconds = sessionFirstStrokeMs > 0 ? (System.currentTimeMillis() - sessionFirstStrokeMs) / 1000f : 0f;
        double kcal = lastStatus != null ? lastStatus.meter.kcal() : 0;
        SessionArtView art = new SessionArtView(this);
        art.setSession(power, rate,
                java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(new java.util.Date()),
                Math.round(sessionMetres()) + " m", PersonalBests.formatTime(seconds),
                (sessionWattSamples > 0 ? Math.round(sessionWattSum / sessionWattSamples) : 0) + " W avg",
                Math.round(kcal) + " kcal");

        FrameLayout frame = new FrameLayout(this);
        frame.addView(art, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView back = chip("\u2039  HOME");
        back.setOnClickListener(v -> showHome());
        bar.addView(back);
        if (BuildConfig.SCREENSHOT_UPLOAD) {
            TextView send = chip("SEND TO LAPTOP");
            send.setOnClickListener(v -> captureScreenshot("session-art"));
            bar.addView(send);
        }
        frame.addView(bar, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        showScreen(frame);
    }

    /** First-run tour and HELP: a few short pages, the last ones about numbers and getting back. */
    private void showHelpPage(int page) {
        String[][] pages = {
                {"Welcome to WAKE",
                        "WAKE reads your rowing monitor and turns every stroke into gauges and games.\n\n"
                                + "Take a stroke now: the needles rise with the drive and ease off after it, "
                                + "the way the boat runs."},
                {"Pick anything",
                        "Every game tunes itself to you. WAKE learns your typical power, speed and stroke "
                                + "rate as you row, so targets stay a stretch, not a wall.\n\n"
                                + "CONTINUE on the home screen takes you straight back to your last game."},
                {"Sessions",
                        "A session starts on your first stroke, or when you tap START SESSION, and it "
                                + "runs across every game you play: one clock, one distance, one row in "
                                + "HISTORY.\n\n"
                                + "HOME does not end it: go home, pick another game, and the clock and "
                                + "distance carry on. The green bar on the home screen shows it running.\n\n"
                                + "END & SAVE when you are done for the day. Leaving WAKE ends it too, and "
                                + "so do ten minutes without a stroke."},
                {"What your numbers mean",
                        String.format(Locale.US, "Split: time per 500 m - lower is faster. Yours is typically %s.\n"
                                        + "Stroke rate: strokes per minute - yours is about %d.\n"
                                        + "Watts: power you put in - typically %d W for you.\n"
                                        + "Drive : recovery: coaches aim for 1 : 2.\n"
                                        + "kcal: food energy, from measured work at 25%% muscle efficiency.",
                                PersonalBests.formatPace((float) profile.typicalSplit()),
                                Math.round(profile.typicalRate()), Math.round(profile.typicalWatts()))},
                {"Real calories",
                        "Tap CALIBRATE with a luggage scale and a tape measure (about 10 minutes) and WAKE "
                                + "measures your work from the paddle itself instead of the monitor's formula."},
                {"Back to Ergatta",
                        "Exit WAKE with the X at the top right. If Ergatta does not read your strokes "
                                + "afterwards, restart the tablet - that always hands the rower back."}
        };
        if (page < 0 || page >= pages.length) {
            return;
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle(pages[page][0] + "  (" + (page + 1) + "/" + pages.length + ")")
                .setMessage(pages[page][1])
                .setNegativeButton("Close", (d, w) -> d.dismiss());
        if (page + 1 < pages.length) {
            dialog.setPositiveButton("Next", (d, w) -> showHelpPage(page + 1));
        } else {
            dialog.setPositiveButton("Row", (d, w) -> d.dismiss());
        }
        dialog.show();
    }

    /** Uploads your best recording at the race distance to the laptop, to hand to a friend. */
    private void shareRecording(GhostRaceGame game) {
        String samples = game.bestRecording();
        if (samples == null || game.bestTime() <= 0) {
            toast("Finish a " + game.raceMeters() + " m race first - your best is what gets shared");
            return;
        }
        if (TextUtils.isEmpty(serverUrl)) {
            toast("Sharing goes through the laptop dashboard - start it first");
            return;
        }
        String name = personalBests.getString("rower.name");
        if (name == null) {
            android.widget.EditText input = new android.widget.EditText(this);
            input.setHint("Your rower name");
            new AlertDialog.Builder(this)
                    .setTitle("Name on your recording")
                    .setView(input)
                    .setNegativeButton("Cancel", (d, w) -> d.dismiss())
                    .setPositiveButton("Share", (d, w) -> {
                        String typed = input.getText().toString().trim();
                        personalBests.putString("rower.name", typed.isEmpty() ? "WAKE rower" : typed);
                        shareRecording(game);
                    })
                    .show();
            return;
        }
        final String base = serverUrl;
        final int meters = game.raceMeters();
        final float time = game.bestTime();
        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                JSONObject body = new JSONObject();
                body.put("name", name);
                body.put("meters", meters);
                body.put("time", time);
                body.put("samples", samples);
                byte[] bytes = body.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                connection = (HttpURLConnection) new URL(base + "/api/ghosts").openConnection();
                connection.setConnectTimeout(3000);
                connection.setReadTimeout(6000);
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(bytes.length);
                OutputStream out = connection.getOutputStream();
                out.write(bytes);
                out.close();
                int code = connection.getResponseCode();
                runOnUiThread(() -> toast(code == 200
                        ? "Shared to the laptop: data/ghosts - copy it to a friend's WAKE laptop"
                        : "Share refused: " + code));
            } catch (IOException | JSONException e) {
                runOnUiThread(() -> toast("Share failed: " + e.getMessage()));
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }, "share-recording").start();
    }

    /** Lists the recordings on the laptop and races the one picked. */
    private void importRecording(GhostRaceGame game) {
        if (TextUtils.isEmpty(serverUrl)) {
            toast("Importing goes through the laptop dashboard - start it first");
            return;
        }
        final String base = serverUrl;
        new Thread(() -> {
            try {
                JSONObject list = new JSONObject(httpGet(base + "/api/ghosts"));
                JSONArray ghosts = list.optJSONArray("ghosts");
                if (ghosts == null || ghosts.length() == 0) {
                    runOnUiThread(() -> toast("No recordings on the laptop yet - SHARE one, or copy a friend's into data/ghosts"));
                    return;
                }
                String[] labels = new String[ghosts.length()];
                String[] ids = new String[ghosts.length()];
                for (int i = 0; i < ghosts.length(); i++) {
                    JSONObject g = ghosts.getJSONObject(i);
                    ids[i] = g.optString("id");
                    labels[i] = g.optString("name") + "  \u00b7  " + g.optInt("meters") + " m  \u00b7  "
                            + PersonalBests.formatTime((float) g.optDouble("time"));
                }
                runOnUiThread(() -> new AlertDialog.Builder(this)
                        .setTitle("Race a recording")
                        .setItems(labels, (d, which) -> new Thread(() -> {
                            try {
                                JSONObject g = new JSONObject(httpGet(base + "/api/ghosts/" + ids[which]));
                                String name = g.optString("name", "Friend");
                                int meters = g.optInt("meters");
                                float time = (float) g.optDouble("time");
                                String samples = g.optString("samples");
                                runOnUiThread(() -> {
                                    game.importFriend(name, meters, time, samples);
                                    toast("Racing " + name + " over " + meters + " m");
                                });
                            } catch (IOException | JSONException e) {
                                runOnUiThread(() -> toast("Import failed: " + e.getMessage()));
                            }
                        }, "import-recording").start())
                        .setNegativeButton("Cancel", (dd, w) -> dd.dismiss())
                        .show());
            } catch (IOException | JSONException e) {
                runOnUiThread(() -> toast("Could not reach the laptop: " + e.getMessage()));
            }
        }, "list-recordings").start();
    }

    private static String httpGet(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        try {
            connection.setConnectTimeout(3000);
            connection.setReadTimeout(6000);
            java.io.InputStream in = connection.getInputStream();
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            in.close();
            return out.toString("UTF-8");
        } finally {
            connection.disconnect();
        }
    }

    /* ---------- calibration ---------- */

    /**
     * Applies stored calibration to the pulse meter at launch, so measured energy works from the
     * first stroke. Measured values (drag, pulses per metre, the monitor-matched scale) are seeds the
     * meter refines; the handle travel and load-scale inertia are the rower's own test results.
     */
    /**
     * Blends the session into the stored profile once it holds enough rowing.
     *
     * @param minMinutes commit only with at least this much rowing - the minute tick waits for ten,
     *                   so a long session is folded in as it goes rather than only at the end
     */
    private void commitProfile(double minMinutes) {
        if (personalBests != null && profile.sessionSamples() >= minMinutes * 60 && profile.commitSession()) {
            personalBests.putString("profile", profile.encode());
        }
    }

    /** Checks the saved power range against the rower's last rows of three minutes or more. */
    private void trueUpProfile() {
        java.util.List<double[]> rows = new java.util.ArrayList<>();
        for (SessionLog.Session s : sessionLog.list()) {
            if (s.durationSeconds >= 180 && s.avgWatts > 0 && !s.simulated && rows.size() < 6) {
                rows.add(new double[]{s.avgWatts, s.durationSeconds / 60.0});
            }
        }
        double[] watts = new double[rows.size()];
        double[] minutes = new double[rows.size()];
        for (int i = 0; i < watts.length; i++) {
            watts[i] = rows.get(i)[0];
            minutes[i] = rows.get(i)[1];
        }
        if (profile.trueUp(watts, minutes)) {
            personalBests.putString("profile", profile.encode());
        }
    }

    private void loadCalibration() {
        PulseMeter meter = s4Protocol.meter();
        meter.setDragSeed(personalBests.get("cal.drag", 0f));
        meter.setPulsesPerMetreSeed(personalBests.get("cal.ppm", 0f));
        meter.setInertiaAutoSeed(personalBests.get("cal.inertiaAuto", 0f));
        meter.setHandleMetresPerPulse(personalBests.get("cal.handle", 0f));
        meter.setInertia(personalBests.get("cal.inertia", 0f));
    }

    /** Keeps what this session measured, once there is enough of it to trust. */
    private void saveMeasuredCalibration() {
        if (personalBests == null) {
            return;
        }
        PulseMeter.Reading r = s4Protocol.meter().reading(System.currentTimeMillis());
        if (r.coastFits >= 10 && r.dragPerInertia > 0) {
            personalBests.putFloat("cal.drag", (float) r.dragPerInertia);
        }
        if (r.pulsesPerMetreMeasured) {
            personalBests.putFloat("cal.ppm", (float) r.pulsesPerMetre);
        }
        double auto = s4Protocol.meter().inertiaAuto();
        if (auto > 0) {
            personalBests.putFloat("cal.inertiaAuto", (float) auto);
        }
    }

    private void openCalibrate() {
        CalibrateGame game = new CalibrateGame(this, (what, value, detail) -> {
            PulseMeter meter = s4Protocol.meter();
            if ("handle".equals(what)) {
                meter.setHandleMetresPerPulse(value);
                personalBests.putFloat("cal.handle", (float) value);
            } else if ("inertia".equals(what)) {
                meter.setInertia(value);
                personalBests.putFloat("cal.inertia", (float) value);
            }
            saveMeasuredCalibration();
            try {
                PulseMeter.Reading r = meter.reading(System.currentTimeMillis());
                JSONObject payload = new JSONObject();
                payload.put("what", what);
                payload.put("value", value);
                payload.put("detail", detail);
                payload.put("dragPerInertia", r.dragPerInertia);
                payload.put("coastFits", r.coastFits);
                payload.put("pulsesPerMetre", r.pulsesPerMetre);
                payload.put("handleMetresPerPulse", r.handleMetresPerPulse);
                payload.put("inertia", r.inertia);
                payload.put("source", r.source.name());
                // Forced: a calibration is rare and is exactly what needs checking on the laptop.
                publishEvent("calibration", payload, true);
            } catch (JSONException e) {
                setUploadStatus("Calibration event failed: " + e.getMessage());
            }
            toast("Calibration saved");
        });
        showGame(game, gameScreen("CALIBRATE", game, null, null, false));
    }

    /** A timed piece on two lane bars. Full-screen instrument, so no vitals strip. */
    private void openZoneRow() {
        ZoneRowGame game = new ZoneRowGame(this, personalBests);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView plan = chip(game.plan().name());
        TextView length = chip(game.lengthLabel());
        plan.setOnClickListener(v -> {
            game.nextPlan();
            plan.setText(game.plan().name());
            length.setText(game.lengthLabel());
        });
        length.setOnClickListener(v -> {
            game.nextPieceLength();
            length.setText(game.lengthLabel());
        });
        row.addView(plan);
        row.addView(length);
        showGame(game, gameScreen("ZONE ROW", game, row, null, false));
    }

        /** All personal bests as a plain list. Rebuilt each time it is opened. */
    private void showRecords() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(12), dp(18), dp(12));
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = new TextView(this);
        back.setText("\u2039  HOME");
        back.setTextSize(13);
        back.setTypeface(Typeface.DEFAULT_BOLD);
        back.setPadding(dp(4), dp(8), dp(14), dp(8));
        back.setTextColor(getColorCompat(R.color.text_secondary));
        back.setOnClickListener(v -> showHome());
        header.addView(back);
        TextView t = new TextView(this);
        t.setText("RECORDS");
        t.setTextSize(15);
        t.setLetterSpacing(0.14f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(getColorCompat(R.color.primary));
        header.addView(t);
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        java.util.TreeMap<String, Object> sorted = new java.util.TreeMap<>(personalBests.all());
        if (sorted.isEmpty()) {
            list.addView(bodyText("No records yet. Finish a game to set one."));
        }
        for (java.util.Map.Entry<String, Object> e : sorted.entrySet()) {
            String key = e.getKey();
            if (key.startsWith("ghost.") || key.startsWith("cal.") || key.startsWith("flight.")
                    || key.startsWith("timelast.") || key.startsWith("timefriend.") || key.equals("regatta.day")
                    || key.equals("regatta.division") || key.equals("hr.max")
                    // 3.22.0: state the games keep between sessions, not achievements.
                    || key.equals("coach.best.drive") || key.equals("coach.best.length")
                    || key.equals("surf.spot") || key.equals("city.districts")
                    || key.startsWith("city.landmark.") || key.equals("grid.battery")
                    // 3.23.1: carried state from the second round of upgrades.
                    || key.equals("collector.bank") || key.startsWith("megapull.week")
                    || key.equals("megapull.tickets") || key.equals("megapull.owned")
                    || key.equals("megapull.rung") || key.startsWith("city.week.")
                    || key.equals("river.frontier") || key.equals("river.dir")
                    || key.equals("river.home") || key.startsWith("river.exp.")
                    || key.equals("river.exp")
                    || key.equals("runner.bank") || key.equals("rocket.credits")
                    // 3.27: which NEW LOOK pills the rower has already opened.
                    || key.startsWith("seen.")
                    // 3.29: story campaigns keep their place; only best and runs are records.
                    || (key.startsWith("starship.") && !key.equals("starship.best")
                            && !key.equals("starship.runs"))
                    || (key.startsWith("dungeon.") && !key.equals("dungeon.best")
                            && !key.equals("dungeon.runs"))
                    // 3.31: each comic's place, versions and wish-list taps. 3.33: a daily
                    // paper's collection stamp is its comic.daily-YYYY-MM-DD.done key, hidden here
                    // too - comics.dailies is the count RECORDS shows.
                    || key.startsWith("comic.")) {
                continue;   // a recording or a calibration constant, not a record
            }
            Object raw = e.getValue();
            if (!(raw instanceof Float)) {
                continue;
            }
            float v = (Float) raw;
            if (Math.abs(v) < 0.0005f) {
                continue;   // a record of nothing is not a record - it only crowds the list
            }
            // crew.time.* and the 500 m daily trial are times too (Crew Boat showed "285" on the emulator).
            String shown = key.startsWith("time.") || key.startsWith("run.streak")
                    || key.startsWith("storm.") || key.startsWith("tug.")
                    || key.startsWith("crew.time.") || key.equals("daily.best.trial_500")
                    || key.equals("zonerow.lock") || key.startsWith("surf.ride")
                    ? PersonalBests.formatTime(v)
                    : key.startsWith("coach.drill.") ? Math.round(v) + "/10"
                    : key.equals("coach.reach") ? Math.round(v * 100f) + " cm"
                    : key.equals("zrun.saved") ? Math.round(v) + " saved"
                    : key.equals("runner.bosses") ? Math.round(v) + " crab kings"
                    : key.equals("river.rapids") ? Math.round(v) + " rocks"
                    : key.equals("river.passed") ? Math.round(v) + " boats"
                    : key.equals("rocket.campaign") ? Math.round(v) + " / 5"
                    : key.matches("rocket\\.m[1-5]") ? Math.round(v) + "% fuel left"
                    : key.equals("rocket.landings") ? Math.round(v) + " boosters"
                    : key.equals("city.landmarks") ? Math.round(v) + " landmarks"
                    : key.equals("coast.lift") ? Math.round(v) + " m"
                    : key.equals("megapull.prize") ? megaPullPrize(v)
                    : key.equals("megapull.wins") ? Math.round(v) + " wins"
                    : key.equals("megapull.steady") ? Math.round(v) + " strokes"
                    : key.equals("canyon.score") ? Math.round(v) + " pts"
                    : key.equals("collector.gold") ? Math.round(v) + " golden fish"
                    : key.equals("daily.best.rate_ladder") ? Math.round(v) + "%"
                    : key.equals("daily.best.neg_split") ? String.format(Locale.US, "%+.1f s", v)
                    : key.equals("grid.held") ? Math.round(v) + " held"
                    : key.equals("tugcup.wins") ? Math.round(v) + " cups"
                    : key.startsWith("intervals.") ? Math.round(v) + "%"
                    : key.equals("journey.total") ? String.format(Locale.US, "%.1f km", v / 1000f)
                    : key.equals("dive.joules") ? String.format(Locale.US, "%.1f m deep", v / 1000f)
                    : key.equals("rocket.altitude") || key.equals("rocket.test60") ? String.format(Locale.US, "%.1f km", v / 1000f)
                    : key.equals("city.tallest") ? Math.round(v) + " floors"
                    : key.equals("surf.ride") ? PersonalBests.formatTime(v)
                    : key.equals("gauges.best500") ? PersonalBests.formatPace(v) + " /500"
                    : key.equals("gauges.powerminute") ? Math.round(v) + " W"
                    : key.equals("shuffle.bosses") ? Math.round(v) + " bosses"
                    // 3.23.1: the second round of upgrades.
                    : key.equals("canyon.exit") || key.equals("chase.exit")
                      || key.equals("crew.regatta.time") ? PersonalBests.formatTime(v)
                    : key.equals("canyon.gold") ? Math.round(v) + " gold rings"
                    : key.equals("chase.gold") ? Math.round(v) + " gold gates"
                    : key.equals("chase.score") || key.equals("collector.rush")
                      || key.equals("megapull.ten") || key.equals("surf.wave")
                      || key.equals("surf.heat") || key.equals("daily.points") ? Math.round(v) + " pts"
                    : key.equals("collector.sets") ? Math.round(v) + " sets"
                    : key.equals("crew.swing") ? Math.round(v) + "%"
                    : key.startsWith("crew.margin.") ? Math.round(v) + " m / 1000"
                    : key.equals("crew.regatta.wins") || key.equals("city.rushwins")
                      || key.equals("race.series.wins") || key.equals("regatta.grudges")
                      || key.equals("headrace.event.wins") ? Math.round(v) + " wins"
                    : key.equals("daily.week.best") ? Math.round(v) + " days"
                    : key.equals("megapull.called") ? Math.round(v) + " calls"
                    : key.startsWith("megapull.rival.") ? Math.round(v) + " pts"
                    : key.equals("grid.contracts") ? Math.round(v) + " contracts"
                    : key.equals("grid.peaks") ? Math.round(v) + " peaks"
                    : key.equals("grid.festivals") ? Math.round(v) + " festivals"
                    : key.equals("grid.towns") ? Math.round(v) + " towns"
                    : key.equals("regatta.grands") ? Math.round(v) + " grand finals"
                    : key.equals("river.pct") ? Math.round(v) + "%"
                    : key.equals("river.exped") ? Math.round(v) + " expeditions"
                    : key.equals("river.cruise") ? String.format(Locale.US, "%.1f km", v)
                    : key.equals("river.weirs") ? Math.round(v) + " weirs"
                    : key.equals("city.civic") ? Math.round(v) + " civic"
                    : key.equals("city.rating") ? skylineRating(v)
                    : key.equals("city.rush") ? Math.round(v) + " floors"
                    : key.equals("city.repairs") ? Math.round(v) + " repairs"
                    : key.equals("city.storms") ? Math.round(v) + " storms"
                    : key.equals("coach.challenge") ? Math.round(v) + " strokes"
                    : key.equals("coach.badges") ? Integer.bitCount(Math.round(v)) + " badges"
                    : key.equals("surf.heatsWon") ? Math.round(v) + " heats"
                    : key.equals("river.km") ? String.format(Locale.US, "%.1f km", v)
                    : key.equals("tugrating.strength") ? Math.round(v) + " strength"
                    : key.equals("coast.fronts") ? Math.round(v) + " fronts"
                    : key.equals("coast.legs") ? Math.round(v) + " legs"
                    : key.equals("coast.photos") ? Math.round(v) + " stars"
                    : key.equals("coast.stamps") ? Math.round(v) + " stamps"
                    : key.equals("coast.migrate") ? Math.round(v) + " km"
                    : key.equals("rocket.xp") ? Math.round(v) + " XP"
                    : key.equals("runner.combo") ? Math.round(v) + "x"
                    : key.equals("runner.daily.runs") ? Math.round(v) + " runs"
                    : key.equals("runner.endless") ? Math.round(v) + " m"
                    : key.equals("tuganchor.held") ? Math.round(v) + " rounds"
                    : key.equals("tugleague.top") ? "division " + Math.round(v)
                    : key.equals("zrun.district") ? Math.round(v) + " districts"
                    : key.equals("zrun.wave") ? Math.round(v) + " waves"
                    : key.equals("river.along") ? Math.round(v) + " m"
                    : key.equals("river.landmarks") ? Math.round(v) + " landmarks"
                    : key.equals("collector.score") ? Math.round(v) + " pts"
                    : key.equals("comics.dailies") ? Math.round(v) + " papers"
                    : String.valueOf(Math.round(v));
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            // Local builds float a camera button over the right edge; keep the values clear of it.
            row.setPadding(dp(12), dp(10), BuildConfig.SCREENSHOT_UPLOAD ? dp(64) : dp(12), dp(10));
            row.setBackgroundColor(getColorCompat(R.color.surface));
            TextView k = new TextView(this);
            k.setText(recordName(key));
            k.setTextSize(13);
            k.setTextColor(getColorCompat(R.color.text_secondary));
            row.addView(k, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView val = new TextView(this);
            val.setText(shown);
            val.setTextSize(15);
            val.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            val.setTextColor(getColorCompat(R.color.primary));
            row.addView(val);
            list.addView(row, marginTop(dp(4)));
        }
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        showScreen(root);
    }

    private static String megaPullPrize(float v) {
        String[] names = {"Mini plush", "Bunny", "Teddy", "Giant bear"};
        int i = Math.round(v) - 1;
        return i >= 0 && i < names.length ? names[i] : String.valueOf(Math.round(v));
    }

    /** Skyline stores the rating as tier + 1; these are the city's own names for them. */
    private static String skylineRating(float v) {
        String[] names = {"Outpost", "Town", "City", "Metropolis", "Megacity"};
        int i = Math.round(v) - 1;
        return i >= 0 && i < names.length ? names[i] : String.valueOf(Math.round(v));
    }

    private static String recordName(String key) {
        // 3.23.1: the second round of upgrades, before any broader prefix below.
        if (key.equals("canyon.gold")) return "Canyon FLY - golden rings";
        if (key.equals("canyon.exit")) return "Canyon FLY - fastest way out";
        if (key.equals("chase.exit")) return "Canyon DRIVE - fastest way out";
        if (key.equals("chase.score")) return "Canyon DRIVE - best run";
        if (key.equals("chase.gold")) return "Canyon DRIVE - golden gates";
        if (key.equals("collector.sets")) return "Collector - prize sets completed";
        if (key.equals("collector.rush")) return "Collector - best gold rush";
        if (key.equals("crew.swing")) return "Crew Boat - best swing";
        if (key.startsWith("crew.margin.")) return "Crew Boat - biggest margin from "
                + key.substring(12).toLowerCase(Locale.US) + " seat";
        if (key.equals("crew.regatta.wins")) return "Crew Boat - regattas won";
        if (key.equals("crew.regatta.time")) return "Crew Boat - fastest regatta";
        if (key.equals("daily.points")) return "Daily Row - points banked";
        if (key.equals("daily.week.best")) return "Daily Row - best week";
        if (key.equals("headrace.event.wins")) return "Head Race - events won";
        if (key.equals("megapull.called")) return "Mega Pull - called shots hit";
        if (key.equals("megapull.ten")) return "Mega Pull - best power ten";
        if (key.startsWith("megapull.rival.")) return "Mega Pull - best against rival "
                + key.substring(15);
        if (key.equals("grid.contracts")) return "Night Grid - contracts delivered";
        if (key.equals("grid.peaks")) return "Night Grid - peak demands covered";
        if (key.equals("grid.festivals")) return "Night Grid - festivals powered";
        if (key.equals("grid.towns")) return "Night Grid - towns connected";
        if (key.equals("race.series.wins")) return "Race - series won";
        if (key.equals("regatta.grands")) return "Regatta - grand finals won";
        if (key.equals("regatta.grudges")) return "Regatta - grudge matches won";
        if (key.equals("river.pct")) return "River Explorer - river explored";
        if (key.equals("river.exped")) return "River Explorer - expeditions completed";
        if (key.equals("river.cruise")) return "River Explorer - longest cruise";
        if (key.equals("river.weirs")) return "River Explorer - weirs portaged";
        if (key.equals("city.civic")) return "Skyline - civic buildings";
        if (key.equals("city.rating")) return "Skyline - city rating";
        if (key.equals("city.rush")) return "Skyline - best build rush";
        if (key.equals("city.rushwins")) return "Skyline - build rushes won";
        if (key.equals("city.repairs")) return "Skyline - repairs made";
        if (key.equals("city.storms")) return "Skyline - storms weathered";
        if (key.equals("coach.challenge")) return "Stroke Coach - longest challenge run";
        if (key.equals("coach.badges")) return "Stroke Coach - badges earned";
        if (key.equals("surf.wave")) return "Wave Rider - best single wave";
        if (key.equals("surf.heat")) return "Wave Rider - best heat score";
        if (key.equals("surf.heatsWon")) return "Wave Rider - heats won";
        if (key.equals("tugrating.strength")) return "Tug of War - crew strength";
        if (key.equals("tuganchor.held")) return "Tug of War - anchor rounds held";
        if (key.equals("tugleague.top")) return "Tug of War - highest division reached";
        if (key.equals("coast.fronts")) return "Coast Flight - weather fronts crossed";
        if (key.equals("coast.legs")) return "Coast Flight - legs of the coast flown";
        if (key.equals("coast.photos")) return "Coast Flight - postcard stars";
        if (key.equals("coast.stamps")) return "Coast Flight - passport stamps";
        if (key.equals("coast.migrate")) return "Coast Flight - furthest with the flock";
        if (key.equals("rocket.xp")) return "Rocket Launch - experience";
        if (key.equals("runner.combo")) return "Row Runner - best combo";
        if (key.equals("runner.daily.runs")) return "Row Runner - daily runs taken";
        if (key.equals("runner.endless")) return "Row Runner - furthest endless run";
        if (key.equals("zrun.district")) return "Zombie Run - districts cleared";
        if (key.equals("zrun.wave")) return "Zombie Run - waves cleared";
        if (key.startsWith("time.")) return key.substring(5) + " m fastest";
        // 3.22.0 upgrades - checked before the broad zonerow./crew.time./daily.best. branches below.
        if (key.equals("zonerow.lock")) return "Zone Row - longest zone + rate lock";
        if (key.equals("zonerow.plan.custom")) return "Zone Row - custom plan on schedule";
        if (key.equals("crew.time.bow.1000")) return "Crew Boat - 1000 m fastest from bow seat";
        if (key.equals("daily.best.rate_ladder")) return "Daily Row - best rate ladder";
        if (key.equals("daily.best.neg_split")) return "Daily Row - best negative split";
        if (key.equals("daily.bosses")) return "Daily Row - Sunday bosses beaten";
        if (key.startsWith("coach.drill.")) return "Stroke Coach - " + key.substring(12) + " drill";
        if (key.equals("coach.reach")) return "Stroke Coach - longest drive length";
        if (key.equals("zrun.saved")) return "Zombie Run - survivors rescued";
        if (key.equals("runner.bosses")) return "Row Runner - crab kings beaten";
        if (key.equals("river.rapids")) return "River Explorer - rocks dodged in rapids";
        if (key.equals("river.passed")) return "River Explorer - boats overtaken";
        if (key.equals("rocket.campaign")) return "Rocket Launch - campaign missions";
        if (key.matches("rocket\\.m[1-5]")) return "Rocket Launch - mission " + key.substring(8) + " best";
        if (key.equals("rocket.landings")) return "Rocket Launch - boosters landed";
        if (key.equals("surf.tricks")) return "Wave Rider - most tricks";
        if (key.startsWith("surf.ride.")) return "Wave Rider - longest ride at " + key.substring(10);
        if (key.equals("city.landmarks")) return "Skyline - landmarks built";
        if (key.equals("coast.postcards")) return "Coast Flight - postcard stars";
        if (key.equals("coast.lift")) return "Coast Flight - most height from rising air";
        if (key.equals("megapull.prize")) return "Mega Pull - best prize";
        if (key.equals("megapull.wins")) return "Mega Pull - strongman wins";
        if (key.equals("megapull.steady")) return "Mega Pull - longest steady run";
        if (key.equals("canyon.score")) return "Canyon - best score";
        if (key.equals("regatta.golds")) return "Regatta - golds";
        if (key.equals("regatta.titles")) return "Regatta - season titles";
        if (key.equals("collector.gold")) return "Collector - golden fish";
        if (key.equals("grid.held")) return "Night Grid - blackouts held off";
        if (key.equals("tugcup.wins")) return "Tug of War - cups won";
        if (key.equals("run.streak")) return "The Run - longest streak";
        if (key.equals("run.score")) return "The Run - most run metres";
        if (key.startsWith("intervals.")) return "Intervals - " + key.substring(10) + " in band";
        if (key.equals("journey.total")) return "Journey - lifetime distance";
        if (key.startsWith("storm.")) return "Storm - survived at " + key.substring(6) + " W";
        if (key.startsWith("ladder.")) return "Sprint Ladder - rung from " + key.substring(7) + " W";
        if (key.startsWith("tug.")) return "Tug of War - held level " + key.substring(4);
        if (key.equals("collector.score")) return "Collector - best score";
        if (key.startsWith("zonerow.plan.")) return "Zone Row - " + key.substring(13) + " on schedule";
        if (key.equals("zonerow.streak")) return "Zone Row - longest streak";
        if (key.startsWith("zonerow.")) return "Zone Row - most metres in " + key.substring(8) + " min";
        if (key.equals("rocket.test60")) return "Rocket - 60 s power test";
        if (key.equals("shuffle.minutes")) return "Shuffle - longest session (minutes)";
        if (key.equals("shuffle.score")) return "Shuffle - best score";
        if (key.equals("shuffle.bosses")) return "Shuffle - boss rounds beaten";
        if (key.equals("gauges.best500")) return "Gauges - best 500 m split held";
        if (key.equals("gauges.powerminute")) return "Gauges - best power minute";
        if (key.equals("river.km")) return "River Explorer - km explored";
        if (key.equals("river.landmarks")) return "River Explorer - landmarks found";
        if (key.equals("river.along")) return "River Explorer - metres up the river";
        if (key.equals("coach.score")) return "Stroke Coach - best session average";
        if (key.equals("coach.bestPower")) return "Stroke Coach - best stroke power (W)";
        if (key.equals("crew.sync")) return "Crew Boat - best crew sync %";
        if (key.startsWith("crew.time.")) return "Crew Boat - " + key.substring(10) + " m fastest";
        if (key.equals("grid.houses")) return "Night Grid - houses in the town";
        if (key.equals("grid.percent")) return "Night Grid - best % lit";
        if (key.equals("grid.joules")) return "Night Grid - lifetime energy (J)";
        if (key.equals("regatta.best")) return "Regatta - highest division (1 club - 6 Olympic)";
        if (key.equals("comics.panels")) return "Comics - boxes read";
        if (key.equals("comics.issues")) return "Comics - issues finished";
        if (key.equals("comics.dailies")) return "Comics - daily papers collected";
        if (key.equals("daily.streak")) return "Daily Row - longest streak (days)";
        if (key.startsWith("daily.best.")) return "Daily Row - best " + key.substring(11).replace('_', ' ');
        if (key.startsWith("timelast.")) return key.substring(9) + " m - last race";
        if (key.equals("dive.joules")) return "Depth Dive - deepest";
        if (key.startsWith("zombie.")) return "Zombie Run - survived vs " + PersonalBests.formatPace(Float.parseFloat(key.substring(7))) + " horde";
        if (key.equals("runner.distance")) return "Row Runner - furthest run";
        if (key.equals("runner.coins")) return "Row Runner - most coins";
        if (key.equals("boss.level")) return "Boss Fight - bosses beaten";
        if (key.equals("canyon.gates")) return "Canyon Flight - most gates";
        if (key.equals("megapull.peak")) return "Mega Pull - peak watts";
        if (key.equals("chase.distance")) return "Canyon Chase - furthest run";
        if (key.equals("rocket.altitude")) return "Rocket Launch - highest altitude";
        if (key.equals("city.blocks")) return "Skyline - blocks placed";
        if (key.equals("city.tallest")) return "Skyline - tallest tower";
        if (key.equals("surf.score")) return "Wave Rider - best session points";
        if (key.equals("surf.ride")) return "Wave Rider - longest ride";
        if (key.equals("fire.best")) return "Fire Brigade - most saved in one visit";
        if (key.equals("fire.buildings")) return "Fire Brigade - buildings saved";
        if (key.equals("space.best")) return "Space - highest wave in one visit";
        if (key.equals("space.kills")) return "Space - raiders destroyed";
        return key;
    }

    /**
     * Coast Flight: a bird flown down an invented coastline, drawn by its own WebGL world in a
     * WebView inside a normal game screen (3.29). Fed straight from the coasted boat speed; nothing
     * is fetched from the network and the laptop is not needed.
     */
    private void openCoastFlight() {
        if (coastFlight == null) {
            coastFlight = new CoastFlightGame(this, personalBests, this);
        }
        showGame(coastFlight, gameScreen("COAST FLIGHT", coastFlight, null, coastFlight.webView()));
        publishSimpleEvent("coast-flight-opened", true);
    }

    /**
     * SPACE (3.36, a test): a 3D dogfight in its own WebGL page, every drive fires. Opened from
     * the diagnostics drawer, not a home card, until the tablet shows it can carry real 3D.
     */
    private void openSpace() {
        if (space == null) {
            space = new SpaceGame(this, personalBests, this);
        }
        showGame(space, gameScreen("SPACE", space, null, space.webView()));
        publishSimpleEvent("space-opened", true);
    }

    /* ---------- HandleSensor.Listener ---------- */

    @Override
    public void onHandleState(String state) {
        handleState = "Handle: " + state;
        log(handleState);
    }

    /**
     * Turn handle roll into a steering axis.
     *
     * <p>Neutral is wherever the handle sat when the first reading arrived, because the sensor
     * can be strapped on at any angle - re-zero from diagnostics after remounting it. A small
     * dead zone keeps the boat straight when you are just rowing.
     */
    @Override
    public void onHandleAngles(float roll, float pitch, float yaw) {
        handleRoll = roll;
        if (Float.isNaN(handleZeroRoll)) {
            handleZeroRoll = roll;
        }
        float offset = roll - handleZeroRoll;
        if (offset > 180f) {
            offset -= 360f;
        } else if (offset < -180f) {
            offset += 360f;
        }
        if (Math.abs(offset) < STEER_DEADZONE_DEG) {
            offset = 0f;
        }
        steering = Math.max(-1f, Math.min(1f, offset / STEER_FULL_DEG));
        if (currentGame != null) {
            currentGame.setSteeringLive(true);
            currentGame.setSteering(steering);
        }
    }

    @Override
    public void onHandleReport(String stage, String detail) {
        log("Handle " + stage + ": " + detail);
        try {
            JSONObject payload = new JSONObject();
            payload.put("stage", stage);
            payload.put("detail", detail == null ? "" : detail);
            publishEvent("handle-sensor", payload, true);
        } catch (JSONException e) {
            setUploadStatus("Event failed: " + e.getMessage());
        }
    }

    /* ---------- HeartRateSensor.Listener ---------- */

    @Override
    public void onHeartState(String state) {
        heartState = "Heart strap: " + state;
        if (heartView != null) {
            heartView.setText(heartState);
        }
        log(heartState);
    }

    @Override
    public void onHeartRate(int bpm) {
        bleHeartRate = bpm;
        if (currentGame != null) {
            currentGame.setHeartRate(bpm);
        }
    }

    @Override
    public void onHeartReport(String stage, String detail) {
        log("Heart " + stage + ": " + detail);
        try {
            JSONObject payload = new JSONObject();
            payload.put("stage", stage);
            payload.put("detail", detail == null ? "" : detail);
            publishEvent("heart-sensor", payload, true);
        } catch (JSONException e) {
            setUploadStatus("Event failed: " + e.getMessage());
        }
    }

    private void startHeartSensor() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {android.Manifest.permission.ACCESS_FINE_LOCATION},
                    PERM_HEART);
            return;
        }
        if (heartSensor == null) {
            heartSensor = new HeartRateSensor(this, this);
        }
        heartSensor.start();
    }

    /** Android 9 returns an empty BLE scan without location permission, and no error with it. */
    private void startHandleSensor() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {android.Manifest.permission.ACCESS_FINE_LOCATION},
                    PERM_SCAN);
            return;
        }
        if (handleSensor == null) {
            handleSensor = new HandleSensor(this, this);
        }
        handleZeroRoll = Float.NaN;
        handleSensor.start();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (requestCode == PERM_HEART) {
            if (results.length > 0
                    && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                startHeartSensor();
            } else {
                onHeartState("location permission refused, cannot scan");
            }
            return;
        }
        if (requestCode == PERM_SCAN) {
            if (results.length > 0
                    && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                startHandleSensor();
            } else {
                handleState = "Handle: location permission refused, cannot scan";
                log(handleState);
            }
            return;
        }
        super.onRequestPermissionsResult(requestCode, permissions, results);
    }

    private String handleLine() {
        if (handleSensor == null) {
            return handleState + "  (tap Find Handle)";
        }
        return String.format(Locale.US, "%s  |  roll %+.1f\u00b0  steer %+.2f",
                handleState, handleRoll, steering);
    }

    /* ---------- SpaceGame.Host ---------- */

    @Override
    public void onSpaceHome() {
        showHome();
    }

    /** Forced like Coast Flight's: engine, perf and page errors are how the tablet is judged. */
    @Override
    public void onSpaceReport(String stage, String detail) {
        log("Space " + stage + ": " + detail);
        try {
            JSONObject payload = new JSONObject();
            payload.put("stage", stage);
            payload.put("detail", detail == null ? "" : detail);
            publishEvent("space", payload, true);
        } catch (JSONException e) {
            setUploadStatus("Event failed: " + e.getMessage());
        }
    }

    /* ---------- ScenePage.Host ---------- */

    /** Forced, like SPACE's: frame times and page errors are how the tablet is judged. */
    @Override
    public void onSceneReport(String scene, String stage, String detail) {
        log("Scene " + scene + " " + stage + ": " + detail);
        try {
            JSONObject payload = new JSONObject();
            payload.put("scene", scene);
            payload.put("stage", stage);
            payload.put("detail", detail == null ? "" : detail);
            publishEvent("scene", payload, true);
        } catch (JSONException e) {
            setUploadStatus("Event failed: " + e.getMessage());
        }
    }

    /* ---------- CoastFlightGame.Host ---------- */

    @Override
    public void onFlightHome() {
        showHome();
    }

    /**
     * Forced onto the wire even with streaming off. There is no emulator for this tablet, so a
     * page failure that does not reach the laptop cannot be seen at all; these are rare and
     * capped at the source.
     */
    @Override
    public void onFlightReport(String stage, String detail) {
        log("Coast Flight " + stage + ": " + detail);
        try {
            JSONObject payload = new JSONObject();
            payload.put("stage", stage);
            payload.put("detail", detail == null ? "" : detail);
            publishEvent("coast-flight", payload, true);
        } catch (JSONException e) {
            setUploadStatus("Event failed: " + e.getMessage());
        }
    }

    /**
     * Photograph the app's own screen and send it to the laptop.
     *
     * <p>This tablet is kiosk-locked: no file manager, no app switcher, and Android's own
     * screenshot lands in a gallery that cannot be opened. Since the app already knows where the
     * laptop is, the shortest path to a usable image is to draw the view hierarchy into a bitmap
     * and POST it.
     *
     * <p>Caveat worth knowing: this renders the <em>views</em>. Every screen here is a custom
     * Canvas view and comes out exactly as seen, but Coast Flight is a WebView drawing WebGL on
     * the GPU, and that surface is not in the view draw pass - it will come out blank. Use the
     * hardware screenshot for that one.
     */
    private void captureScreenshot(String label) {
        // Wrapped rather than guarded with an early return: SCREENSHOT_UPLOAD is a
        // compile-time constant, so with it false javac omits this whole block and the
        // published APK does not contain the upload path at all - verifiable with
        // `strings` on the dex, which is the point.
        if (BuildConfig.SCREENSHOT_UPLOAD) {
            if (TextUtils.isEmpty(serverUrl)) {
                toast("No laptop found - screenshot needs the dashboard running");
                return;
            }
            View root = getWindow().getDecorView().getRootView();
            if (root.getWidth() <= 0 || root.getHeight() <= 0) {
                return;
            }
            final Bitmap shot;
            try {
                shot = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
            } catch (OutOfMemoryError e) {
                toast("Not enough memory for a screenshot");
                return;
            }
            // Never photograph the camera button itself. An INVISIBLE child is skipped by the draw
            // pass immediately, with no layout, so hiding it just for this call is enough.
            if (shotButton != null) {
                shotButton.setVisibility(View.INVISIBLE);
            }
            // The 3D pages are drawn by the GPU, outside the view draw pass, and came out blank (3.39).
            // PixelCopy reads the window as shown; give the button's absence a moment to reach it.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                root.postDelayed(() -> {
                    try {
                        android.view.PixelCopy.request(getWindow(), shot, result -> {
                            if (result != android.view.PixelCopy.SUCCESS) {
                                root.draw(new Canvas(shot));
                            }
                            sendScreenshot(label, shot);
                        }, new Handler(Looper.getMainLooper()));
                    } catch (IllegalArgumentException e) {
                        root.draw(new Canvas(shot));
                        sendScreenshot(label, shot);
                    }
                }, 80);
                return;
            }
            root.draw(new Canvas(shot));
            sendScreenshot(label, shot);
        }
    }

    private void sendScreenshot(String label, Bitmap shot) {
        if (BuildConfig.SCREENSHOT_UPLOAD) {
            if (shotButton != null) {
                shotButton.setVisibility(View.VISIBLE);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            shot.compress(Bitmap.CompressFormat.PNG, 100, out);
            shot.recycle();
            final byte[] png = out.toByteArray();
            final String base = serverUrl;
            toast("Screenshot " + (png.length / 1024) + " kB - sending");
            new Thread(() -> {
                HttpURLConnection connection = null;
                try {
                    connection = (HttpURLConnection) new URL(base + "/api/screenshot").openConnection();
                    connection.setConnectTimeout(3000);
                    connection.setReadTimeout(8000);
                    connection.setRequestMethod("POST");
                    connection.setRequestProperty("Content-Type", "image/png");
                    connection.setRequestProperty("X-Shot-Name", label);
                    connection.setFixedLengthStreamingMode(png.length);
                    connection.setDoOutput(true);
                    OutputStream stream = connection.getOutputStream();
                    stream.write(png);
                    stream.close();
                    final int code = connection.getResponseCode();
                    runOnUiThread(() -> toast(code == 200 ? "Screenshot saved on the laptop"
                            : "Screenshot rejected: " + code));
                } catch (IOException e) {
                    runOnUiThread(() -> toast("Screenshot failed: " + e.getMessage()));
                } finally {
                    if (connection != null) {
                        connection.disconnect();
                    }
                }
            }, "screenshot").start();
        }
    }

    /**
     * A Bluetooth gamepad arrives as ordinary Android input, so there is no Bluetooth code here
     * and none is needed: pair it in Settings and the events simply show up. That is the whole
     * argument for a controller over a handle-mounted IMU - no firmware, no sensor fusion, and
     * an absolute stick position instead of a tilt that has to be told apart from acceleration.
     */
    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        if ((event.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                && event.getAction() == MotionEvent.ACTION_MOVE) {
            padX = axis(event, MotionEvent.AXIS_X);
            padY = axis(event, MotionEvent.AXIS_Y);
            if (padX == 0f && padY == 0f) {
                // Some pads (a sideways Joy-Con among them) report the stick on the hat or the
                // second axis pair instead.
                padX = axis(event, MotionEvent.AXIS_Z);
                padY = axis(event, MotionEvent.AXIS_RZ);
            }
            InputDevice device = event.getDevice();
            controllerName = device != null ? device.getName() : "gamepad";
            padLastMs = System.currentTimeMillis();
            return true;
        }
        return super.onGenericMotionEvent(event);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (event != null && (event.getSource() & InputDevice.SOURCE_GAMEPAD)
                == InputDevice.SOURCE_GAMEPAD && keyCode != KeyEvent.KEYCODE_BACK) {
            padButton = KeyEvent.keyCodeToString(keyCode).replace("KEYCODE_", "");
            InputDevice device = event.getDevice();
            controllerName = device != null ? device.getName() : "gamepad";
            padLastMs = System.currentTimeMillis();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** Axis value with the device's own dead zone applied, so a worn stick does not drift. */
    private static float axis(MotionEvent event, int which) {
        InputDevice device = event.getDevice();
        float value = event.getAxisValue(which);
        if (device != null) {
            InputDevice.MotionRange range = device.getMotionRange(which, event.getSource());
            if (range != null && Math.abs(value) <= range.getFlat()) {
                return 0f;
            }
        }
        return Math.abs(value) < 0.08f ? 0f : value;
    }

    /** What the diagnostics drawer shows about the controller, if there is one. */
    private String controllerLine() {
        StringBuilder found = new StringBuilder();
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (device == null) {
                continue;
            }
            int sources = device.getSources();
            boolean pad = (sources & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                    || (sources & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
            if (pad) {
                if (found.length() > 0) {
                    found.append(", ");
                }
                found.append(device.getName());
            }
        }
        if (found.length() == 0) {
            return "Controller: none paired";
        }
        boolean live = System.currentTimeMillis() - padLastMs < 3000;
        return "Controller: " + found
                + (live ? String.format(Locale.US, "  |  X %+.2f  Y %+.2f  %s", padX, padY, padButton)
                        : "  |  paired, no input yet - move a stick");
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        log(message);
    }

    /**
     * Report what this tablet could talk to besides USB.
     *
     * <p>Sent once at startup so the question "can this thing take a Bluetooth sensor at all" is
     * answered from the capture rather than by buying hardware first. Reading the adapter needs
     * only the normal BLUETOOTH permission; nothing is scanned, paired or connected.
     */
    /**
     * Every camera the tablet reports: facing, hardware level, sensor size, frame-rate ranges and
     * whether it can find faces in hardware. Characteristics only - the camera is never opened.
     */
    private org.json.JSONArray describeCameras() {
        org.json.JSONArray out = new org.json.JSONArray();
        try {
            android.hardware.camera2.CameraManager cm = (android.hardware.camera2.CameraManager)
                    getSystemService(CAMERA_SERVICE);
            if (cm == null) {
                return out;
            }
            for (String id : cm.getCameraIdList()) {
                android.hardware.camera2.CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                JSONObject cam = new JSONObject();
                cam.put("id", id);
                Integer facing = ch.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING);
                cam.put("facing", facing == null ? "?" : facing == 0 ? "front" : facing == 1 ? "back" : "external");
                Integer level = ch.get(android.hardware.camera2.CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL);
                cam.put("hwLevel", level == null ? -1 : level);
                android.util.Size px = ch.get(android.hardware.camera2.CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
                cam.put("sensor", px == null ? "?" : px.getWidth() + "x" + px.getHeight());
                int[] faceModes = ch.get(android.hardware.camera2.CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES);
                cam.put("faceModes", faceModes == null ? "" : java.util.Arrays.toString(faceModes));
                Integer maxFaces = ch.get(android.hardware.camera2.CameraCharacteristics.STATISTICS_INFO_MAX_FACE_COUNT);
                cam.put("maxFaces", maxFaces == null ? 0 : maxFaces);
                android.util.Range<Integer>[] fps = ch.get(android.hardware.camera2.CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
                cam.put("fps", fps == null ? "" : java.util.Arrays.toString(fps));
                out.put(cam);
            }
        } catch (Exception e) {
            // A refusal (no camera service, a locked-down build) is itself the answer.
            JSONObject err = new JSONObject();
            try {
                err.put("error", String.valueOf(e.getMessage()));
            } catch (JSONException ignored) {
                // nothing more to say
            }
            out.put(err);
        }
        return out;
    }

    private void publishCapabilities() {
        try {
            JSONObject payload = new JSONObject();
            boolean le = getPackageManager().hasSystemFeature(
                    android.content.pm.PackageManager.FEATURE_BLUETOOTH_LE);
            BluetoothAdapter adapter = null;
            boolean enabled = false;
            try {
                adapter = BluetoothAdapter.getDefaultAdapter();
                enabled = adapter != null && adapter.isEnabled();
            } catch (RuntimeException e) {
                // Some locked-down builds refuse the adapter outright; that is itself the answer.
                payload.put("bluetoothError", String.valueOf(e.getMessage()));
            }
            payload.put("bluetoothLe", le);
            payload.put("bluetoothAdapter", adapter != null);
            payload.put("bluetoothEnabled", enabled);
            payload.put("androidSdk", Build.VERSION.SDK_INT);
            payload.put("controllers", controllerLine());
            payload.put("screenWidthPx", getResources().getDisplayMetrics().widthPixels);
            payload.put("screenHeightPx", getResources().getDisplayMetrics().heightPixels);
            payload.put("density", getResources().getDisplayMetrics().density);
            // 3.29: is head-steering with the front camera possible at all? Reading a camera's
            // characteristics needs no permission and opens nothing - no frame is captured.
            payload.put("cameraFront", getPackageManager().hasSystemFeature(
                    android.content.pm.PackageManager.FEATURE_CAMERA_FRONT));
            payload.put("cameras", describeCameras());
            publishEvent("device-capabilities", payload, true);
            log("Bluetooth LE " + (le ? "supported" : "NOT supported")
                    + ", adapter " + (adapter != null ? (enabled ? "on" : "off") : "absent"));
        } catch (JSONException e) {
            setUploadStatus("Capability report failed: " + e.getMessage());
        }
    }

    /** Which screen is on show, for naming the saved file. */
    private String screenLabel() {
        if (currentGame != null) {
            return currentGame.getClass().getSimpleName().replace("Game", "");
        }
        if (screenHost != null && screenHost.getChildCount() > 0
                && screenHost.getChildAt(0) == instrumentsScreen) {
            return "gauges";
        }
        return "home";
    }

    private void openSkyline() {
        SkylineGame game = new SkylineGame(this, personalBests);
        showGame(game, gameScreen("SKYLINE", game, null));
    }

    private void openWaveRider() {
        WaveRiderGame game = new WaveRiderGame(this, personalBests);
        showGame(game, gameScreen("WAVE RIDER", game, null));
    }

    private void openRocketLaunch() {
        RocketLaunchGame game = new RocketLaunchGame(this, personalBests);
        TextView mode = chip("LAUNCH");
        mode.setOnClickListener(v -> {
            game.setTestMode(!game.testMode());
            mode.setText(game.testMode() ? "60 S TEST" : "LAUNCH");
        });
        showGame(game, gameScreen("ROCKET LAUNCH", game, mode));
    }

    private void openMegaPull() {
        MegaPullGame game = new MegaPullGame(this, personalBests);
        showGame(game, gameScreen("MEGA PULL", game, null));
    }

    private void openZombieRun() {
        ZombieRunGame game = new ZombieRunGame(this, personalBests);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView pace = chip("horde " + PersonalBests.formatPace(game.hordePace()));
        pace.setOnClickListener(v -> {
            int i = 0;
            for (int k = 0; k < PACE_CHOICES.length; k++) {
                if (PACE_CHOICES[k] == game.hordePace()) {
                    i = (k + 1) % PACE_CHOICES.length;
                }
            }
            game.setHordePace(PACE_CHOICES[i]);
            pace.setText("horde " + PersonalBests.formatPace(PACE_CHOICES[i]));
            game.start();
        });
        row.addView(pace);
        showGame(game, gameScreen("ZOMBIE RUN", game, row));
    }

    private void openRowRunner() {
        RowRunnerGame game = new RowRunnerGame(this, personalBests);
        showGame(game, gameScreen("ROW RUNNER", game, null));
    }

    /** Standard game chrome: a header with back, then the game filling the rest. */
    private View gameScreen(String title, GameView game, View controls) {
        return gameScreen(title, game, controls, null);
    }

    /**
     * As above, but with {@code overlay} stacked on top of the game view.
     *
     * <p>For a screen whose visible surface is not a canvas - Coast Flight's WebView. The
     * GameView stays underneath at full size so its frame loop keeps running, because that loop
     * is what advances the coast physics and pushes data into the page.
     */
    private View gameScreen(String title, GameView game, View controls, View overlay) {
        return gameScreen(title, game, controls, overlay, true);
    }

    /** @param vitals false for a screen that is itself a full instrument panel (ZONE ROW). */
    private View gameScreen(String title, GameView game, View controls, View overlay,
                            boolean vitals) {
        // Every open* method builds the screen in the showGame(...) argument list, so this runs
        // just before showGame and is what names the session row.
        lastGameTitle = title;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(10), dp(12), dp(8));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = new TextView(this);
        back.setText("‹  HOME");
        back.setTextSize(19);
        back.setLetterSpacing(0.08f);
        back.setTypeface(Typeface.DEFAULT_BOLD);
        back.setPadding(dp(6), dp(10), dp(20), dp(10));
        back.setTextColor(getColorCompat(R.color.text_secondary));
        back.setOnClickListener(v -> showHome());
        header.addView(back);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(21);
        t.setSingleLine(true);
        t.setLetterSpacing(0.14f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(getColorCompat(R.color.primary));
        header.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(pacificClock(22));
        gameClock = null;   // the stopwatch lives in the vitals strip now
        if (controls != null) {
            header.addView(controls);
        }
        // Every game gets the session button at the end of its header, so a session can be ended
        // from wherever the rower finishes - no trip home first.
        gameSessionChip = sessionChip();
        header.addView(gameSessionChip);
        root.addView(header);

        if (vitals) {
            // Vitals across the top of every game: stopwatch, speed, power, pace, rate, distance.
            gameStrip = new GaugeStripView(this);
            // Long-press anywhere on the strip to photograph the screen. Deliberately invisible:
            // every game already has the strip, and none of them need another control.
            if (BuildConfig.SCREENSHOT_UPLOAD) {
                gameStrip.setOnLongClickListener(v -> {
                    captureScreenshot(screenLabel());
                    return true;
                });
            }
            // 62dp -> 74dp -> 92dp -> 116dp. This strip is the instrument during a game and the
            // figure the rower actually watches, and after a 25-minute piece on the tablet their
            // verdict was that it should be bigger still. The games lose 24dp of scenery for it.
            LinearLayout.LayoutParams stripParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(116));
            stripParams.topMargin = dp(4);
            root.addView(gameStrip, stripParams);
        } else {
            gameStrip = null;
            // No strip to long-press, so the screenshot gesture moves onto the game itself.
            if (BuildConfig.SCREENSHOT_UPLOAD) {
                game.setOnLongClickListener(v -> {
                    captureScreenshot(screenLabel());
                    return true;
                });
            }
        }

        LinearLayout.LayoutParams gameParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        gameParams.topMargin = dp(4);
        // Coast Flight and SPACE keep one game for the app's life, so on a second visit it is
        // still inside the screen it was last shown in. Adding it again threw "The specified
        // child already has a parent" and closed WAKE (3.36.3).
        if (game.getParent() instanceof ViewGroup) {
            ((ViewGroup) game.getParent()).removeView(game);
        }
        // The game's own page (CANYON, RIVER) goes over the game and under SHUFFLE's overlay.
        View page = game.pageView();
        if (overlay == null && page == null) {
            root.addView(game, gameParams);
        } else {
            FrameLayout stack = new FrameLayout(this);
            stack.addView(game, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            for (View over : new View[] {page, overlay}) {
                if (over == null) {
                    continue;
                }
                // The overlay outlives the screen it was last in, so detach it first.
                if (over.getParent() instanceof ViewGroup) {
                    ((ViewGroup) over.getParent()).removeView(over);
                }
                stack.addView(over, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            }
            root.addView(stack, gameParams);
        }
        return root;
    }

    private TextView chip(String text) {
        TextView c = new TextView(this);
        c.setText(text);
        // 12sp -> 16sp (3.29): every header button is read and hit from the seat, mid-row.
        c.setTextSize(16);
        c.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        c.setPadding(dp(16), dp(11), dp(16), dp(11));
        c.setTextColor(getColorCompat(R.color.text_primary));
        c.setBackgroundColor(getColorCompat(R.color.surface_alt));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.leftMargin = dp(8);
        c.setLayoutParams(params);
        return c;
    }

    /**
     * The time in California at the top of every screen (3.29, the rower's ask: "a clock at the
     * top, PST"). Pinned to America/Los_Angeles whatever the tablet's own zone is; 'zz' prints PST
     * or PDT as the season says. TextClock ticks once a minute when the format has no seconds.
     */
    private TextView pacificClock(float sp) {
        android.widget.TextClock c = new android.widget.TextClock(this);
        c.setTimeZone("America/Los_Angeles");
        c.setFormat12Hour("h:mm a zz");
        c.setFormat24Hour("h:mm a zz");
        c.setTextSize(sp);
        c.setTypeface(Typeface.DEFAULT_BOLD);
        c.setLetterSpacing(0.04f);
        c.setTextColor(getColorCompat(R.color.text_primary));
        c.setPadding(dp(16), dp(4), dp(16), dp(4));
        c.setSingleLine(true);
        return c;
    }


    private View buildInstruments() {
        int pad = dp(12);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, dp(8));

        root.addView(buildHeader());

        // 3.30 look ("make the gauges more awesome"): one drive signal for the whole cluster, read
        // from the paddle's pulses, so the dials, the wheel and the bars flare on the same stroke.
        // It is visual only - the needles' values and their coast are exactly what they were.
        GaugeDrive drive = new GaugeDrive();
        drive.setMeter(s4Protocol.meter());

        // Gauges carry the session; everything else supports them. The dials are now height-bound
        // and get the room the connection line and Diagnostics button used to take (both moved
        // into the footer beside the coach's dock), so they are about half as big again.
        LinearLayout gauges = new LinearLayout(this);
        gauges.setOrientation(LinearLayout.HORIZONTAL);
        speedGauge = new GaugeView(this, "SPEED", "m/s",
                getColorCompat(R.color.primary), 5f, 1).coastDown(BoatSpeedModel.COAST_BASE_S, BoatSpeedModel.COAST_PER_MPS_S).attack(4.0f)
                .drive(drive).onPaddle().zones(profileZones(0));
        // Power winds down with the same shape as speed: 3 s plus 0.03 s per watt, ~7 s from 130 W.
        powerGauge = new GaugeView(this, "POWER", "watts",
                getColorCompat(R.color.accent_blue), 250f, 0).coastDown(3f, 0.03f).attack(4.5f)
                .drive(drive).zones(profileZones(1));
        rateGauge = new GaugeView(this, "RATE", "str/min",
                getColorCompat(R.color.warn), 45f, 0).coasting(1.8f, 1.2f)
                .drive(drive).zones(profileZones(2));
        gauges.addView(dialCard(speedGauge, false));
        gauges.addView(dialCard(powerGauge, false));
        gauges.addView(dialCard(rateGauge, true));
        LinearLayout.LayoutParams gaugeRow = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 2.05f);
        gaugeRow.topMargin = dp(8);
        root.addView(gauges, gaugeRow);

        // Water wheel beside the trace.
        LinearLayout traceRow = new LinearLayout(this);
        traceRow.setOrientation(LinearLayout.HORIZONTAL);

        paddleView = new PaddleView(this);
        paddleView.setDrive(drive);
        traceRow.addView(instrumentCard("WATER", paddleView), traceParams(1f, true));

        // Stroke shape between the wheel and the trace: the last four drives from the pulse meter.
        // It is also the view handed every pulse-meter reading, so it feeds the drive signal.
        strokeShapeView = new StrokeShapeView(this);
        strokeShapeView.setDrive(drive);
        traceRow.addView(instrumentCard("STROKE SHAPE", strokeShapeView), traceParams(1.3f, true));

        // Rhythm: drive against recovery, aiming at 1:2.
        ratioDial = new GaugeRatioDialView(this);
        traceRow.addView(instrumentCard("RHYTHM  ·  DRIVE : RECOVERY", ratioDial), traceParams(1.1f, true));

        sparkline = new SparklineView(this);
        android.text.SpannableStringBuilder sparkTitle = new android.text.SpannableStringBuilder();
        appendColored(sparkTitle, "BOAT SPEED", getColorCompat(R.color.primary));
        sparkTitle.append("  /  ");
        appendColored(sparkTitle, "POWER", getColorCompat(R.color.accent_blue));
        sparkTitle.append("  ·  LAST 60 SECONDS");
        traceRow.addView(instrumentCard(sparkTitle, sparkline), traceParams(2.0f, false));

        LinearLayout.LayoutParams traceParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        traceParams.topMargin = dp(6);
        root.addView(traceRow, traceParams);

        View metrics = buildMetricGrid();
        styleMetricGrid(metrics);
        root.addView(metrics, marginTop(dp(6)));

        // One bar per stroke, coloured against the session's average.
        powerStrip = new GaugePowerStripView(this);
        LinearLayout stripWrap = new LinearLayout(this);
        stripWrap.setOrientation(LinearLayout.VERTICAL);
        stripWrap.setPadding(dp(14), dp(6), dp(14), dp(6));
        stripWrap.setBackground(instrumentBackground(false));
        stripWrap.addView(instrumentLabel("POWER PER STROKE  ·  AGAINST YOUR AVERAGE"));
        stripWrap.addView(powerStrip, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50)));
        root.addView(stripWrap, marginTop(dp(6)));

        // Footer: the coach's dock owns the right; the power and rate bars, the connection line
        // and Diagnostics share the left. The row is the dock's reserved slot - before 3.24 the
        // dock floated over the POWER PER STROKE card - so its height is the dock's plus margin.
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout status = new LinearLayout(this);
        status.setOrientation(LinearLayout.VERTICAL);
        status.setBackground(instrumentBackground(false));
        status.setPadding(dp(14), dp(8), dp(14), dp(6));

        powerBar = new BarMeterView(this, "POWER", getColorCompat(R.color.primary), 250f);
        rateBar = new BarMeterView(this, "STROKE RATE", getColorCompat(R.color.accent_blue), 40f);
        powerBar.setDrive(drive);
        rateBar.setDrive(drive);
        LinearLayout bars = new LinearLayout(this);
        bars.setOrientation(LinearLayout.HORIZONTAL);
        // A gap between the two: on the tablet the power bar's value ran straight into the rate
        // bar's label ("59 WSTROKE RATE").
        LinearLayout.LayoutParams powerParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        powerParams.rightMargin = dp(32);
        bars.addView(powerBar, powerParams);
        bars.addView(rateBar, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        status.addView(bars, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout statusLine = new LinearLayout(this);
        statusLine.setOrientation(LinearLayout.HORIZONTAL);
        statusLine.setGravity(Gravity.CENTER_VERTICAL);
        buildConnectionBanner();
        connectionBanner.setBackground(null);
        connectionBanner.setTextSize(13);
        connectionBanner.setPadding(0, 0, dp(12), 0);
        connectionBanner.setSingleLine(true);
        connectionBanner.setEllipsize(TextUtils.TruncateAt.END);
        statusLine.addView(connectionBanner, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        // Diagnostics live at the bottom, out of the way until asked for.
        diagnosticsToggle = button("Diagnostics");
        diagnosticsToggle.setOnClickListener(v -> setDiagnosticsOpen(true));
        GradientDrawable diagBg = new GradientDrawable();
        diagBg.setColor(getColorCompat(R.color.surface_alt));
        diagBg.setCornerRadius(dp(8));
        diagBg.setStroke(Math.max(1, dp(1)), 0xFF2A3649);
        diagnosticsToggle.setBackground(diagBg);
        diagnosticsToggle.setTextSize(14);
        diagnosticsToggle.setLetterSpacing(0.1f);
        diagnosticsToggle.setTextColor(getColorCompat(R.color.text_secondary));
        diagnosticsToggle.setMinHeight(0);
        diagnosticsToggle.setMinimumHeight(0);
        diagnosticsToggle.setPadding(dp(22), dp(8), dp(22), dp(8));
        statusLine.addView(diagnosticsToggle, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams statusLineParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        statusLineParams.topMargin = dp(4);
        status.addView(statusLine, statusLineParams);

        footer.addView(status, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        // The dock is min(width - 32, 560) wide, 16 in from the screen's right edge.
        footer.addView(new View(this), new LinearLayout.LayoutParams(
                dp(584), LinearLayout.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(126));
        footerParams.topMargin = dp(6);
        root.addView(footer, footerParams);

        // The coach layer sits over the instruments, and the end-of-piece card over both.
        FrameLayout stack = new FrameLayout(this);
        stack.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        gaugeCoach = new GaugeCoachView(this, gaugeCoachHost());
        stack.addView(gaugeCoach, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // The coach's dock (112 dp) is bottom-right; centre it in the footer, its reserved slot, so
        // it covers nothing above and nothing below.
        final View dockSlot = footer;
        stack.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (gaugeCoach != null && dockSlot.getHeight() > 0) {
                gaugeCoach.setBottomInset(stack.getHeight() - dockSlot.getBottom()
                        + (dockSlot.getHeight() - dp(112)) / 2f - dp(12));
            }
        });
        pieceSummary = new GaugeSummaryView(this);
        stack.addView(pieceSummary, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return stack;
    }

    /* ---------- the GAUGES screen's look (3.30): helpers used only by buildInstruments ---------- */

    /** The rower's own range for a dial: 0 speed, 1 watts, 2 rate. Read live, never a constant. */
    private GaugeView.Zones profileZones(final int which) {
        return new GaugeView.Zones() {
            private double[] range() {
                RowerProfile p = profile;
                return which == 0 ? p.speed : which == 1 ? p.watts : p.rate;
            }

            @Override
            public float low() {
                return (float) range()[0];
            }

            @Override
            public float typical() {
                return (float) range()[1];
            }

            @Override
            public float high() {
                return (float) range()[2];
            }
        };
    }

    /** A dark card with a faint top light and a hairline edge; dials get a deeper one. */
    private GradientDrawable instrumentBackground(boolean dial) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                dial ? new int[]{0xFF141C29, 0xFF0B1018} : new int[]{0xFF131A26, 0xFF0E131C});
        g.setCornerRadius(dp(10));
        g.setStroke(Math.max(1, dp(1)), 0xFF1F2938);
        return g;
    }

    /** Card captions, 13 sp: read from the seat, an arm's length further than a desk. */
    private TextView instrumentLabel(CharSequence text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(13);
        label.setLetterSpacing(0.12f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setTextColor(getColorCompat(R.color.text_secondary));
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        return label;
    }

    private LinearLayout instrumentCard(CharSequence title, View content) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(8), dp(12), dp(8));
        card.setBackground(instrumentBackground(false));
        card.addView(instrumentLabel(title));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        p.topMargin = dp(4);
        card.addView(content, p);
        return card;
    }

    private LinearLayout.LayoutParams traceParams(float weight, boolean gapAfter) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight);
        if (gapAfter) {
            p.rightMargin = dp(6);
        }
        return p;
    }

    /** A dial is its own card: the GaugeView draws inside its padding over the card background. */
    private View dialCard(GaugeView gauge, boolean last) {
        gauge.setBackground(instrumentBackground(true));
        gauge.setPadding(dp(8), dp(8), dp(8), dp(6));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        if (!last) {
            p.rightMargin = dp(6);
        }
        gauge.setLayoutParams(p);
        return gauge;
    }

    private static void appendColored(android.text.SpannableStringBuilder b, String text, int color) {
        int start = b.length();
        b.append(text);
        b.setSpan(new android.text.style.ForegroundColorSpan(color), start, b.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /**
     * The tiles keep their figures and their sizes; only the cards change - rounded, spaced, and
     * captions at 13 sp instead of 9. Walks what {@link #buildMetricGrid} built rather than
     * changing it, so the builder itself is untouched.
     */
    private void styleMetricGrid(View grid) {
        if (!(grid instanceof ViewGroup)) {
            return;
        }
        ViewGroup rows = (ViewGroup) grid;
        for (int i = 0; i < rows.getChildCount(); i++) {
            View row = rows.getChildAt(i);
            if (!(row instanceof ViewGroup)) {
                continue;
            }
            if (i > 0 && row.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                ((LinearLayout.LayoutParams) row.getLayoutParams()).topMargin = dp(6);
            }
            ViewGroup cells = (ViewGroup) row;
            for (int j = 0; j < cells.getChildCount(); j++) {
                View cell = cells.getChildAt(j);
                cell.setBackground(instrumentBackground(false));
                cell.setPadding(dp(14), dp(7), dp(14), dp(7));
                if (cell.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                    ((LinearLayout.LayoutParams) cell.getLayoutParams()).rightMargin =
                            j < cells.getChildCount() - 1 ? dp(6) : 0;
                }
                if (cell instanceof ViewGroup && ((ViewGroup) cell).getChildCount() > 0
                        && ((ViewGroup) cell).getChildAt(0) instanceof TextView) {
                    TextView caption = (TextView) ((ViewGroup) cell).getChildAt(0);
                    caption.setTextSize(13);
                    caption.setLetterSpacing(0.12f);
                    caption.setTextColor(getColorCompat(R.color.text_secondary));
                }
            }
        }
    }

    /**
     * What the gauges' coach layer reads and writes. Thresholds come from the rower's own profile,
     * never from a constant: "above typical watts" and "hold the top of your range" mean different
     * numbers for different rowers, and the profile is what knows them.
     */
    private GaugeCoachView.Host gaugeCoachHost() {
        return new GaugeCoachView.Host() {
            @Override
            public float bestSplitSeconds() {
                return personalBests.get("gauges.best500", 0f);
            }

            @Override
            public void saveBestSplit(float seconds) {
                personalBests.recordLowest("gauges.best500", seconds);
            }

            @Override
            public boolean savePowerMinute(float averageWatts) {
                return personalBests.recordHighest("gauges.powerminute", averageWatts);
            }

            @Override
            public double typicalWatts() {
                return profile.typicalWatts();
            }

            @Override
            public double pushWatts() {
                // 85% of the way from the rower's low to high watts: hard, and reachable.
                return profile.wattsAt(0.85);
            }

            @Override
            public double typicalRate() {
                return profile.typicalRate();
            }

            @Override
            public void openPiece(int minutes) {
                openZoneRowAt(minutes);
            }
        };
    }

    /** Zone Row at a given length, for the coach's warm-up offer. */
    private void openZoneRowAt(int minutes) {
        ZoneRowGame game = new ZoneRowGame(this, personalBests);
        // The length chip cycles; walk it round at most one full turn onto the one asked for.
        for (int i = 0; i < 6 && game.pieceMinutes() != minutes; i++) {
            game.nextPieceLength();
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView plan = chip(game.plan().name());
        TextView length = chip(game.lengthLabel());
        plan.setOnClickListener(v -> {
            game.nextPlan();
            plan.setText(game.plan().name());
            length.setText(game.lengthLabel());
        });
        length.setOnClickListener(v -> {
            game.nextPieceLength();
            length.setText(game.lengthLabel());
        });
        row.addView(plan);
        row.addView(length);
        showGame(game, gameScreen("ZONE ROW", game, row, null, false));
    }

    /** Tap the PACE tile: off, then targets around the rower's typical split, fastest last. */
    private void cyclePaceTarget() {
        double typical = profile.typicalSplit();
        int t = (int) Math.round(typical >= 80 && typical <= 300 ? typical : 128);
        int[] choices = {0, t + 5, t + 2, t - 2, t - 5};
        int next = 1;
        for (int i = 0; i < choices.length; i++) {
            if (Math.round(paceTargetSec) == choices[i]) {
                next = (i + 1) % choices.length;
            }
        }
        setPaceTarget(choices[next]);
        personalBests.putString("gauges.target", String.valueOf(choices[next]));
    }

    private void setPaceTarget(float seconds) {
        paceTargetSec = seconds > 0 ? seconds : 0;
        if (paceCaption != null) {
            paceCaption.setText(paceTargetSec > 0
                    ? "PACE /500  \u00b7  TARGET " + PersonalBests.formatPace(paceTargetSec)
                    : "PACE /500  \u00b7  TAP FOR TARGET");
        }
        paceTargetColor = 0;   // recoloured on the next tick
    }

    /** Colours the pace tile and the speed dial against the target split, once per UI tick. */
    private void applyPaceTarget() {
        if (paceValue == null || speedGauge == null) {
            return;
        }
        int color;
        if (paceTargetSec <= 0) {
            color = getColorCompat(R.color.primary);
            speedGauge.setTarget(Float.NaN, color);
        } else {
            // Green on or under the target, amber within four seconds, red beyond; neutral until
            // there is a pace to judge.
            float diff = shownPace - paceTargetSec;
            color = shownPace <= 0 ? getColorCompat(R.color.text_primary)
                    : getColorCompat(diff <= 0.5f ? R.color.primary : diff <= 4f ? R.color.warn : R.color.bad);
            speedGauge.setTarget(500f / paceTargetSec, shownPace <= 0 ? getColorCompat(R.color.primary) : color);
        }
        if (color != paceTargetColor) {
            paceTargetColor = color;
            paceValue.setTextColor(color);
        }
    }

    /**
     * A stroke closed by the pulse meter: lays the best-glide ghost from this catch, adds a bar to
     * the power strip and moves the rhythm dial. The stroke's power is the meter's measured
     * average when it has one, else the mean of the monitor's readings across the stroke.
     */
    private void onGaugeStroke(S4Protocol.Status status) {
        gaugeWattSum += Math.max(0, status.watts);
        gaugeWattSamples++;
        PulseMeter.Stroke stroke = status.meter.lastStroke;
        if (stroke == null || stroke == lastGaugeStroke) {
            return;
        }
        boolean first = lastGaugeStroke == null;
        lastGaugeStroke = stroke;
        float mean = gaugeWattSamples > 0 ? (float) (gaugeWattSum / gaugeWattSamples) : status.watts;
        gaugeWattSum = 0;
        gaugeWattSamples = 0;
        lastCatchMs = System.currentTimeMillis();
        sparkline.markStroke();
        if (!first) {
            float power = !Double.isNaN(stroke.averagePowerW) && stroke.averagePowerW > 0
                    ? (float) stroke.averagePowerW : mean;
            powerStrip.addStroke(power);
        }
        ratioDial.update(status.meter, status.strokeRatePrecise);
    }

    /** Tracks the piece being rowed, and brings up the summary card when it ends. */
    private void trackPiece(S4Protocol.Status status) {
        if (status.stillRowing) {
            if (!pieceActive) {
                pieceActive = true;
                pieceStartMs = System.currentTimeMillis();
                pieceStartStrokes = status.strokes;
                pieceStartWork = status.meter.workJoules;
                pieceStartKcal = status.meter.kcal();
                pieceStartDistance = targetDistance;
                piecePeakWatts = 0;
                pieceBestPace = 0;
            }
            piecePeakWatts = Math.max(piecePeakWatts, status.watts);
            int pace = status.paceSecondsPer500m;
            if (pace >= 60 && pace <= 600 && (pieceBestPace == 0 || pace < pieceBestPace)) {
                pieceBestPace = pace;
            }
            if (pieceSummary != null && pieceSummary.isShowing()) {
                pieceSummary.hide();
            }
            return;
        }
        if (!pieceActive) {
            return;
        }
        pieceActive = false;
        int strokes = status.strokes - pieceStartStrokes;
        float seconds = (System.currentTimeMillis() - pieceStartMs) / 1000f;
        if (strokes < 10) {
            return;
        }
        // Every real piece counts toward the session best, even one rowed in a game, so a
        // "SESSION BEST" on the gauges means best of the whole session.
        boolean newPeak = piecePeakWatts > sessionPeakWatts && sessionPeakWatts > 0;
        sessionPeakWatts = Math.max(sessionPeakWatts, piecePeakWatts);
        if (pieceSummary == null || screenHost.getChildCount() == 0
                || screenHost.getChildAt(0) != instrumentsScreen) {
            return;
        }
        float kj = (float) Math.max(0, (status.meter.workJoules - pieceStartWork) / 1000.0);
        boolean measured = status.meter.source == PulseMeter.EnergySource.PULSES_CALIBRATED;
        String kcal = (measured ? "" : "~") + Math.round(Math.max(0, status.meter.kcal() - pieceStartKcal)) + " kcal";
        int metres = Math.max(0, Math.round(targetDistance - pieceStartDistance));
        pieceSummary.show(piecePeakWatts, pieceBestPace, kj, kcal,
                metres + " m  \u00b7  " + PersonalBests.formatTime(seconds) + "  \u00b7  " + strokes + " strokes",
                newPeak);
    }

    /** Diagnostics slides in over the instruments, full height and scrollable. */
    private void addDiagnosticsDrawer(FrameLayout frame) {
        diagnosticsScrim = new View(this);
        diagnosticsScrim.setBackgroundColor(0xAA000000);
        diagnosticsScrim.setVisibility(View.GONE);
        diagnosticsScrim.setOnClickListener(v -> setDiagnosticsOpen(false));
        frame.addView(diagnosticsScrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setBackgroundColor(getColorCompat(R.color.surface));
        drawer.setPadding(dp(14), dp(12), dp(14), dp(12));
        // Swallow taps so they do not fall through to the scrim and close the drawer.
        drawer.setClickable(true);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("DIAGNOSTICS");
        title.setTextSize(12);
        title.setLetterSpacing(0.14f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(getColorCompat(R.color.text_faint));
        header.addView(title, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = new TextView(this);
        close.setText("\u2715");
        close.setTextSize(17);
        close.setPadding(dp(14), dp(8), dp(6), dp(8));
        close.setTextColor(getColorCompat(R.color.text_secondary));
        close.setOnClickListener(v -> setDiagnosticsOpen(false));
        header.addView(close);
        drawer.addView(header);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        diagnosticsPanel = buildDiagnosticsPanel();
        scroll.addView(diagnosticsPanel);
        drawer.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        int width = Math.min(dp(460), (int) (getResources().getDisplayMetrics().widthPixels * 0.62f));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                width, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.END);
        frame.addView(drawer, params);
        drawer.setTranslationX(width);
        drawer.setVisibility(View.GONE);
        diagnosticsDrawer = drawer;
        diagnosticsDrawerWidth = width;
    }

    private void setDiagnosticsOpen(boolean open) {
        if (diagnosticsDrawer == null || open == diagnosticsOpen) {
            return;
        }
        diagnosticsOpen = open;
        if (open) {
            showLog();
            diagnosticsDrawer.setVisibility(View.VISIBLE);
            diagnosticsScrim.setVisibility(View.VISIBLE);
            diagnosticsDrawer.animate().translationX(0).setDuration(220).start();
        } else {
            diagnosticsDrawer.animate().translationX(diagnosticsDrawerWidth).setDuration(180)
                    .withEndAction(() -> {
                        diagnosticsDrawer.setVisibility(View.GONE);
                        diagnosticsScrim.setVisibility(View.GONE);
                    }).start();
        }
    }

    private View gaugeCell(GaugeView gauge, float weight) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setPadding(dp(6), dp(6), dp(6), dp(6));
        cell.setBackgroundColor(getColorCompat(R.color.surface));
        cell.addView(gauge, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight);
        params.rightMargin = dp(3);
        return wrap(cell, params);
    }

    private View wrap(View view, LinearLayout.LayoutParams params) {
        view.setLayoutParams(params);
        return view;
    }

    private TextView cardLabel(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(9);
        label.setLetterSpacing(0.12f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setTextColor(getColorCompat(R.color.text_faint));
        return label;
    }

    private LinearLayout.LayoutParams sparkParams(LinearLayout.LayoutParams params) {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT) {{
            topMargin = params.topMargin;
        }};
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        title.setText(APP_NAME);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(26);
        title.setLetterSpacing(0.18f);
        title.setTextColor(getColorCompat(R.color.primary));
        titles.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Ergatta rower link  ·  v" + BuildConfig.VERSION_NAME);
        subtitle.setTextColor(getColorCompat(R.color.text_faint));
        subtitle.setTextSize(10);
        titles.addView(subtitle);

        header.addView(titles, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(pacificClock(22));

        gaugesSessionChip = sessionChip();
        header.addView(gaugesSessionChip);

        // Only visible while a shuffle is holding behind this screen.
        shuffleReturnChip = chip("◀  BACK TO SHUFFLE");
        shuffleReturnChip.setTypeface(Typeface.DEFAULT_BOLD);
        shuffleReturnChip.setTextColor(getColorCompat(R.color.primary));
        shuffleReturnChip.setVisibility(View.GONE);
        shuffleReturnChip.setOnClickListener(v -> shuffleBackToGame());
        header.addView(shuffleReturnChip);

        stateChip = new TextView(this);
        stateChip.setText("WAITING");
        stateChip.setTypeface(Typeface.DEFAULT_BOLD);
        stateChip.setTextSize(16);
        stateChip.setLetterSpacing(0.08f);
        stateChip.setPadding(dp(16), dp(11), dp(16), dp(11));
        stateChip.setTextColor(getColorCompat(R.color.text_faint));
        stateChip.setBackgroundColor(getColorCompat(R.color.surface));
        header.addView(stateChip);

        TextView exitIcon = new TextView(this);
        exitIcon.setText("\u2715");
        exitIcon.setTextSize(16);
        exitIcon.setGravity(Gravity.CENTER);
        exitIcon.setTextColor(getColorCompat(R.color.text_faint));
        exitIcon.setBackgroundColor(getColorCompat(R.color.surface));
        // Small target, but still big enough to hit with a sweaty hand mid-row.
        exitIcon.setPadding(dp(16), dp(11), dp(16), dp(11));
        exitIcon.setContentDescription("Exit");
        exitIcon.setText("\u2039  HOME");
        exitIcon.setTextSize(17);
        exitIcon.setLetterSpacing(0.08f);
        exitIcon.setTypeface(Typeface.DEFAULT_BOLD);
        exitIcon.setOnClickListener(v -> showHome());
        LinearLayout.LayoutParams exitParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        exitParams.leftMargin = dp(6);
        header.addView(exitIcon, exitParams);

        return header;
    }

    private View buildConnectionBanner() {
        connectionBanner = new TextView(this);
        connectionBanner.setText("USB not connected. Tap Open in diagnostics.");
        connectionBanner.setTextSize(12);
        connectionBanner.setPadding(dp(12), dp(9), dp(12), dp(9));
        connectionBanner.setTextColor(getColorCompat(R.color.text_secondary));
        connectionBanner.setBackgroundColor(getColorCompat(R.color.surface_alt));
        return connectionBanner;
    }

    /** Two rows of four, so nothing is orphaned on its own line. */
    private View buildMetricGrid() {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = metricRow();
        elapsedValue = addMetric(top, "TIME", "0:00", true);
        // Deliberately out of step with the other tiles: this is the figure being watched.
        elapsedValue.setTextSize(38);
        distanceValue = addMetric(top, "DISTANCE", "0 m", false);
        paceValue = addMetric(top, "PACE /500", "--:--", true);
        View paceCell = (View) paceValue.getParent();
        paceCaption = (TextView) ((ViewGroup) paceCell).getChildAt(0);
        paceCell.setClickable(true);
        paceCell.setOnClickListener(v -> cyclePaceTarget());
        String savedTarget = personalBests.getString("gauges.target");
        float target = 0;
        try {
            target = savedTarget != null ? Float.parseFloat(savedTarget) : 0;
        } catch (NumberFormatException ignored) {
            // an unreadable saved target is simply no target
        }
        setPaceTarget(target);
        kcalValue = addMetric(top, "KCAL", "0", false);
        grid.addView(top);

        LinearLayout bottom = metricRow();
        strokeRateValue = addMetric(bottom, "STROKES/MIN", "0", false);
        wattsValue = addMetric(bottom, "POWER", "0 W", false);
        strokesValue = addMetric(bottom, "STROKES", "0", false);
        workValue = addMetric(bottom, "WORK", "0 kJ", false);
        grid.addView(bottom, marginTop(dp(2)));

        return grid;
    }

    private LinearLayout metricRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private View card(View content, String heading) {
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.setPadding(dp(12), dp(10), dp(12), dp(10));
        wrapper.setBackgroundColor(getColorCompat(R.color.surface));

        TextView label = new TextView(this);
        label.setText(heading);
        label.setTextSize(10);
        label.setLetterSpacing(0.12f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setTextColor(getColorCompat(R.color.text_faint));
        wrapper.addView(label);

        wrapper.addView(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(96)));
        return wrapper;
    }

    private LinearLayout buildDiagnosticsPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        s4StatusValue = bodyText("Latest packet: waiting");
        s4StatusValue.setTypeface(Typeface.MONOSPACE);
        s4StatusValue.setTextSize(10);
        s4StatusValue.setPadding(dp(10), dp(8), dp(10), dp(8));
        s4StatusValue.setBackgroundColor(getColorCompat(R.color.surface));
        panel.addView(s4StatusValue);

        serverUrlInput = new EditText(this);
        serverUrlInput.setSingleLine(true);
        serverUrlInput.setText(serverUrl);
        serverUrlInput.setHint("Laptop URL, for example http://192.168.1.25:8787");
        serverUrlInput.setTextSize(13);
        serverUrlInput.setTextColor(getColorCompat(R.color.text_primary));
        serverUrlInput.setSelectAllOnFocus(false);
        serverUrlInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                serverUrl = normalizedServerUrl(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
                // Persist once the field settles, not on every keystroke.
                saveServerUrl(normalizedServerUrl(s.toString()));
            }
        });
        panel.addView(serverUrlInput, marginTop(dp(8)));

        LinearLayout uploadControls = new LinearLayout(this);
        uploadControls.setOrientation(LinearLayout.HORIZONTAL);
        uploadControls.setGravity(Gravity.CENTER_VERTICAL);

        CheckBox autoConnectCheckBox = new CheckBox(this);
        autoConnectCheckBox.setText("Auto-connect");
        autoConnectCheckBox.setTextSize(12);
        autoConnectCheckBox.setTextColor(getColorCompat(R.color.text_primary));
        autoConnectCheckBox.setChecked(true);
        autoConnectCheckBox.setOnCheckedChangeListener((v, checked) -> {
            autoConnect = checked;
            if (checked) {
                userClosedConnection = false;
            }
        });
        panel.addView(autoConnectCheckBox);

        CheckBox autoUploadCheckBox = new CheckBox(this);
        autoUploadCheckBox.setText("Stream to laptop");
        autoUploadCheckBox.setTextSize(12);
        autoUploadCheckBox.setTextColor(getColorCompat(R.color.text_primary));
        autoUploadCheckBox.setChecked(autoUpload);
        autoUploadCheckBox.setOnCheckedChangeListener((v, checked) -> setStreaming(checked));
        streamCheckBox = autoUploadCheckBox;
        uploadControls.addView(autoUploadCheckBox, weightParams());

        Button testUpload = button("Test");
        testUpload.setOnClickListener(v -> publishSimpleEvent("manual-test", true));
        uploadControls.addView(testUpload, weightParams());

        Button findLaptop = button("Find Laptop");
        findLaptop.setOnClickListener(v -> discoverLaptop());
        uploadControls.addView(findLaptop, weightParams());

        if (BuildConfig.SCREENSHOT_UPLOAD) {
            Button shotButton = button("Screenshot");
            shotButton.setOnClickListener(v -> {
                setDiagnosticsOpen(false);
                // Let the drawer finish sliding out, or it ends up in the picture.
                screenHost.postDelayed(() -> captureScreenshot(screenLabel()), 450);
            });
            uploadControls.addView(shotButton, weightParams());
        }

        Button snapshotButton = button("Snapshot");
        snapshotButton.setOnClickListener(v -> sendSnapshot("manual", true));
        uploadControls.addView(snapshotButton, weightParams());
        panel.addView(uploadControls, marginTop(dp(4)));

        // Backup and restore. Both go to the laptop and both are allowed to fail quietly: it is
        // usually off, and nothing here may stand between the rower and the next stroke.
        LinearLayout backupControls = new LinearLayout(this);
        backupControls.setOrientation(LinearLayout.HORIZONTAL);
        Button backupNow = button("Back Up Now");
        backupNow.setOnClickListener(v -> {
            backupToLaptop(true);
            toast(TextUtils.isEmpty(serverUrl)
                    ? "No laptop found yet - the backup will go when one is"
                    : "Backing up " + profiles.active().name + " to the laptop");
        });
        backupControls.addView(backupNow, weightParams());
        Button restore = button("Restore from Laptop");
        restore.setOnClickListener(v -> confirmRestore());
        backupControls.addView(restore, weightParams());
        panel.addView(backupControls, marginTop(dp(4)));

        handleView = new TextView(this);
        handleView.setText(handleState);
        handleView.setTextColor(getColorCompat(R.color.text_faint));
        handleView.setTextSize(11);
        panel.addView(handleView, marginTop(dp(6)));

        LinearLayout handleControls = new LinearLayout(this);
        handleControls.setOrientation(LinearLayout.HORIZONTAL);
        Button findHandle = button("Find Handle");
        findHandle.setOnClickListener(v -> startHandleSensor());
        handleControls.addView(findHandle, weightParams());
        Button zeroHandle = button("Centre Steering");
        zeroHandle.setOnClickListener(v -> {
            handleZeroRoll = handleRoll;
            steering = 0f;
            toast("Steering centred at " + Math.round(handleRoll) + "\u00b0");
        });
        handleControls.addView(zeroHandle, weightParams());
        panel.addView(handleControls, marginTop(dp(4)));

        heartView = new TextView(this);
        heartView.setText(heartState);
        heartView.setTextColor(getColorCompat(R.color.text_faint));
        heartView.setTextSize(11);
        panel.addView(heartView, marginTop(dp(6)));
        LinearLayout heartControls = new LinearLayout(this);
        heartControls.setOrientation(LinearLayout.HORIZONTAL);
        Button findHeart = button("Find Heart Strap");
        findHeart.setOnClickListener(v -> startHeartSensor());
        heartControls.addView(findHeart, weightParams());
        Button maxHeart = button("Max HR " + Math.round(personalBests.get("hr.max", 185f)));
        maxHeart.setOnClickListener(v -> {
            int next = Math.round(personalBests.get("hr.max", 185f)) + 5;
            if (next > 200) {
                next = 170;
            }
            personalBests.putFloat("hr.max", next);
            maxHeart.setText("Max HR " + next);
        });
        heartControls.addView(maxHeart, weightParams());
        panel.addView(heartControls, marginTop(dp(4)));

        controllerView = new TextView(this);
        controllerView.setText("Controller: none paired");
        controllerView.setTextColor(getColorCompat(R.color.text_faint));
        controllerView.setTextSize(11);
        panel.addView(controllerView, marginTop(dp(6)));

        uploadStatusView = new TextView(this);
        uploadStatusView.setText("Laptop upload: waiting");
        uploadStatusView.setTextColor(getColorCompat(R.color.text_faint));
        uploadStatusView.setTextSize(11);
        panel.addView(uploadStatusView);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);

        Button refresh = button("Refresh");
        refresh.setOnClickListener(v -> refreshDevices());
        controls.addView(refresh, weightParams());

        Button open = button("Open");
        open.setOnClickListener(v -> requestOrOpenSelected());
        controls.addView(open, weightParams());

        Button close = button("Close");
        close.setOnClickListener(v -> {
            userClosedConnection = true;
            closeCurrentConnection();
        });
        controls.addView(close, weightParams());

        Button clear = button("Clear");
        clear.setOnClickListener(v -> {
            synchronized (logText) {
                logText.setLength(0);
            }
            logView.setText("");
        });
        controls.addView(clear, weightParams());
        panel.addView(controls, marginTop(dp(4)));

        baudSpinner = new Spinner(this);
        List<String> baudLabels = new ArrayList<>();
        for (int baud : BAUD_RATES) {
            baudLabels.add(baud + " baud");
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, baudLabels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        baudSpinner.setAdapter(adapter);
        baudSpinner.setSelection(4);
        baudSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                selectedBaud = BAUD_RATES[position];
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                selectedBaud = 19200;
            }
        });
        panel.addView(baudSpinner);

        TextView gapLabel = new TextView(this);
        gapLabel.setText("Command gap (lower = faster gauges, may destabilise the write path)");
        gapLabel.setTextSize(10);
        gapLabel.setTextColor(getColorCompat(R.color.text_faint));
        panel.addView(gapLabel);

        Spinner gapSpinner = new Spinner(this);
        List<String> gapLabels = new ArrayList<>();
        for (int gap : COMMAND_GAPS_MS) {
            gapLabels.add(gap + " ms");
        }
        ArrayAdapter<String> gapAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, gapLabels);
        gapAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        gapSpinner.setAdapter(gapAdapter);
        gapSpinner.setSelection(2);
        gapSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                commandGapMs = COMMAND_GAPS_MS[position];
                log("Command gap set to " + commandGapMs + " ms");
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                commandGapMs = 150;
            }
        });
        panel.addView(gapSpinner);

        TextView dragLabel = new TextView(this);
        dragLabel.setText("Coast feel - match it to how the paddle actually slows");
        dragLabel.setTextSize(10);
        dragLabel.setTextColor(getColorCompat(R.color.text_faint));
        panel.addView(dragLabel);

        Spinner dragSpinner = new Spinner(this);
        ArrayAdapter<String> dragAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, new ArrayList<>(
                        java.util.Arrays.asList(DRAG_LABELS)));
        dragAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        dragSpinner.setAdapter(dragAdapter);
        dragSpinner.setSelection(2);
        dragSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                float k = DRAG_OPTIONS[position];
                coastDrag = k;
                speedGauge.setDrag(k);
                paddleView.setDrag(k);
                if (currentGame != null) {
                    currentGame.setDrag(k);
                }
                log("Coast drag set to " + k + " (" + DRAG_LABELS[position] + ")");
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        panel.addView(dragSpinner);

        panel.addView(sectionHeader("USB devices"));
        ScrollView devicesScroll = new ScrollView(this);
        deviceList = new LinearLayout(this);
        deviceList.setOrientation(LinearLayout.VERTICAL);
        devicesScroll.addView(deviceList);
        panel.addView(devicesScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(190)));

        statusView = new TextView(this);
        statusView.setTextColor(getColorCompat(R.color.text_faint));
        statusView.setTextSize(11);
        panel.addView(statusView);

        panel.addView(sectionHeader("Raw input / event log"));
        ScrollView logScroll = new ScrollView(this);
        logView = new TextView(this);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextSize(10);
        logView.setTextColor(getColorCompat(R.color.text_secondary));
        logView.setPadding(dp(8), dp(8), dp(8), dp(8));
        logView.setBackgroundColor(getColorCompat(R.color.surface));
        logScroll.addView(logView);
        panel.addView(logScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(260)));

        return panel;
    }

    private LinearLayout.LayoutParams marginTop(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = top;
        return params;
    }

    private void refreshDevices() {
        closeCurrentConnection();

        devices.clear();
        selectedDevice = null;
        deviceList.removeAllViews();

        HashMap<String, UsbDevice> deviceMap = usbManager.getDeviceList();
        devices.addAll(deviceMap.values());
        statusView.setText(devices.size() + " USB device(s) visible to Android");

        if (devices.isEmpty()) {
            TextView empty = bodyText("No USB devices are visible yet. Connect the rower USB cable, then tap Refresh.");
            deviceList.addView(empty);
            log("Refresh: no USB devices found");
            sendSnapshot("refresh-empty", false);
            return;
        }

        for (UsbDevice device : devices) {
            Button row = button(deviceSummary(device));
            row.setAllCaps(false);
            row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            row.setOnClickListener(v -> selectDevice(device));
            deviceList.addView(row, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));

            TextView detail = bodyText(deviceDetails(device));
            detail.setPadding(dp(8), 0, dp(8), dp(10));
            deviceList.addView(detail);
        }

        selectDevice(preferredDevice());
        log("Refresh: " + devices.size() + " USB device(s) found");
        sendSnapshot("refresh", false);

        if (autoConnect && !userClosedConnection && !isSerialOpen()) {
            log("Auto-connecting to " + friendlyDeviceName(selectedDevice));
            requestOrOpenSelected();
        }
    }

    /** Prefer a device an actual serial driver claims over whatever the device map lists first. */
    private UsbDevice preferredDevice() {
        for (UsbDevice device : devices) {
            if (UsbSerialProber.getDefaultProber().probeDevice(device) != null) {
                return device;
            }
        }
        return devices.get(0);
    }

    private void selectDevice(UsbDevice device) {
        selectedDevice = device;
        statusView.setText("Selected " + friendlyDeviceName(device)
                + " | permission: " + (usbManager.hasPermission(device) ? "yes" : "no"));
        log("Selected " + deviceSummary(device));
        publishDeviceEvent("device-selected", device, false);
    }

    private boolean isSerialOpen() {
        return openSerialPort != null;
    }

    private void requestOrOpenSelected() {
        resetReopenBudget();
        userClosedConnection = false;
        if (selectedDevice == null) {
            log("Open requested, but no device is selected");
            publishSimpleEvent("open-without-device", false);
            return;
        }

        if (!usbManager.hasPermission(selectedDevice)) {
            log("Requesting USB permission for " + friendlyDeviceName(selectedDevice));
            publishDeviceEvent("permission-requested", selectedDevice, false);
            usbManager.requestPermission(selectedDevice, permissionIntent);
            return;
        }

        openSelectedDevice();
    }

    private void openSelectedDevice() {
        if (selectedDevice == null) {
            return;
        }

        closeCurrentConnection();

        UsbSerialDriver driver = UsbSerialProber.getDefaultProber().probeDevice(selectedDevice);
        if (driver != null && !driver.getPorts().isEmpty()) {
            openSerial(selectedDevice, driver);
        } else {
            openRawUsb(selectedDevice);
        }
    }

    private void resetReopenBudget() {
        reopenCount.set(0);
        writePathStalled = false;
    }

    private void openSerial(UsbDevice device, UsbSerialDriver driver) {
        UsbDeviceConnection connection = usbManager.openDevice(device);
        if (connection == null) {
            log("Could not open USB device connection");
            publishDeviceEvent("open-failed", device, false);
            return;
        }

        UsbSerialPort port = driver.getPorts().get(0);
        try {
            port.open(connection);
            port.setParameters(selectedBaud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
            try {
                port.setDTR(true);
                port.setRTS(true);
            } catch (IOException e) {
                log("Serial control line setup skipped: " + e.getMessage());
            }
            openConnection = connection;
            openSerialPort = port;
            dataInterface = findBulkInterface(device);
            controlInterface = findControlInterface(device);
            log("Opened serial driver " + driver.getClass().getSimpleName()
                    + " at " + selectedBaud + " 8N1");
            publishDeviceEvent("serial-opened", device, true);
            startSerialReader(port);
            startS4Polling(port);
            startStatusHeartbeat();
        } catch (IOException e) {
            log("Serial open failed: " + e.getMessage());
            publishErrorEvent("serial-open-failed", e.getMessage(), true);
            safeClose(port);
            connection.close();
        }
    }

    /** The CDC communication (control) interface - class 2 - the one a kernel ACM driver binds. */
    private static UsbInterface findControlInterface(UsbDevice device) {
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface candidate = device.getInterface(i);
            if (candidate.getInterfaceClass() == UsbConstants.USB_CLASS_COMM) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Take the rower's interfaces back from whatever grabbed them.
     *
     * <p>Measured on 3.9.3: about 2.7s after WAKE opens the port, another owner takes the
     * interface - a non-forcing claim fails - and both directions die together. The owner is most
     * likely the kernel cdc_acm driver re-binding: a forcing claim can detach a kernel driver but
     * not another app's handle, and forcing claims succeeded 18 of 18 times on 3.9.1.
     *
     * <p>The user chose to have WAKE take the rower back while WAKE is on screen. That is only
     * acceptable because {@link #onStop} gives it straight back the moment WAKE is not, so Ergatta
     * keeps working as the fallback.
     *
     * <p>Control interface first, then data: the order the library claims them in at open, and
     * the kernel driver binds the control interface and claims data through it.
     */
    private boolean reclaimInterfaces(String reason) {
        UsbDeviceConnection connection = openConnection;
        if (connection == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (now - lastReclaimMs < RECLAIM_MIN_GAP_MS) {
            return false;
        }
        lastReclaimMs = now;
        boolean control;
        boolean data;
        synchronized (ioLock) {
            control = controlInterface != null && connection.claimInterface(controlInterface, true);
            data = dataInterface != null && connection.claimInterface(dataInterface, true);
        }
        reclaimsThisSession++;
        if (reclaimsThisSession <= 3 || now - lastReclaimReportMs > 5000) {
            lastReclaimReportMs = now;
            try {
                JSONObject payload = new JSONObject();
                payload.put("reason", reason);
                payload.put("controlClaimed", control);
                payload.put("dataClaimed", data);
                payload.put("reclaimsThisSession", reclaimsThisSession);
                publishEvent("s4-interface-reclaimed", payload, true);
            } catch (JSONException e) {
                setUploadStatus("Reclaim report failed: " + e.getMessage());
            }
        }
        return data;
    }

    /** The interface holding the bulk OUT endpoint we write commands to. */
    private static UsbInterface findBulkInterface(UsbDevice device) {
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface candidate = device.getInterface(i);
            for (int e = 0; e < candidate.getEndpointCount(); e++) {
                UsbEndpoint endpoint = candidate.getEndpoint(e);
                if (endpoint.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK
                        && endpoint.getDirection() == UsbConstants.USB_DIR_OUT) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private void openRawUsb(UsbDevice device) {
        UsbDeviceConnection connection = usbManager.openDevice(device);
        if (connection == null) {
            log("Could not open raw USB device connection");
            publishDeviceEvent("open-failed", device, false);
            return;
        }

        UsbInterface usbInterface = null;
        UsbEndpoint inputEndpoint = null;

        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface candidate = device.getInterface(i);
            for (int e = 0; e < candidate.getEndpointCount(); e++) {
                UsbEndpoint endpoint = candidate.getEndpoint(e);
                boolean input = endpoint.getDirection() == UsbConstants.USB_DIR_IN;
                boolean readableType = endpoint.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK
                        || endpoint.getType() == UsbConstants.USB_ENDPOINT_XFER_INT;
                if (input && readableType) {
                    usbInterface = candidate;
                    inputEndpoint = endpoint;
                    break;
                }
            }
            if (inputEndpoint != null) {
                break;
            }
        }

        if (usbInterface == null || inputEndpoint == null) {
            connection.close();
            log("No readable bulk/interrupt input endpoint found on this USB device");
            publishDeviceEvent("no-readable-endpoint", device, false);
            return;
        }

        if (!connection.claimInterface(usbInterface, true)) {
            connection.close();
            log("Could not claim USB interface " + usbInterface.getId());
            publishDeviceEvent("claim-interface-failed", device, false);
            return;
        }

        openConnection = connection;
        claimedInterface = usbInterface;
        log("Opened raw USB interface " + usbInterface.getId()
                + ", endpoint 0x" + hex2(inputEndpoint.getAddress()));
        publishDeviceEvent("raw-usb-opened", device, false);
        startRawUsbReader(connection, inputEndpoint);
    }

    private void startSerialReader(UsbSerialPort port) {
        reading.set(true);
        readerThread = new Thread(() -> {
            byte[] buffer = new byte[512];
            log("Serial reader started");
            publishSimpleEvent("serial-reader-started", false);
            while (reading.get()) {
                try {
                    int count;
                    synchronized (ioLock) {
                        count = port.read(buffer, READ_TIMEOUT_MS);
                    }
                    if (count > 0) {
                        logBytes("SER", buffer, count);
                    }
                } catch (IOException e) {
                    if (reading.get()) {
                        log("Serial read stopped: " + e.getMessage());
                        publishErrorEvent("serial-read-stopped", e.getMessage(), true);
                    }
                    break;
                }
            }
            log("Serial reader stopped");
            publishSimpleEvent("serial-reader-stopped", false);
        }, "serial-reader");
        readerThread.start();
    }

    private void startS4Polling(UsbSerialPort port) {
        s4Protocol.reset();
        updateRowingStatus(s4Protocol.snapshot(), true);
        protocolPolling.set(true);
        protocolWriterThread = new Thread(() -> {
            int consecutiveWriteFailures = 0;
            try {
                lastS4Command = "USB";
                if (!sendStartCommand(port)) {
                    writePathStalled = true;
                    log("S4 did not accept the USB start command; reopening");
                    publishSimpleEvent("s4-start-failed", true);
                    scheduleReopen();
                    return;
                }
                Thread.sleep(commandGapMs);

                while (protocolPolling.get()) {
                    String command = s4Protocol.beginNextPoll();
                    if (TextUtils.isEmpty(command)) {
                        log("Monitor refused every memory address; staying open to read pulses only");
                        publishSimpleEvent("s4-polling-paused", false);
                        break;
                    }
                    lastS4Command = command.trim();

                    byte[] commandBytes = command.getBytes(StandardCharsets.US_ASCII);
                    IOException writeError = null;
                    boolean written = false;
                    long retryStart = System.currentTimeMillis();
                    for (int attempt = 0; attempt < WRITE_RETRIES && protocolPolling.get(); attempt++) {
                        try {
                            synchronized (ioLock) {
                                port.write(commandBytes, WRITE_TIMEOUT_MS);
                            }
                            written = true;
                            break;
                        } catch (IOException e) {
                            writeError = e;
                            // Report what the USB stack says on the first refusal; if its raw
                            // transfer went through, the command was delivered.
                            if (attempt == 0 && probeWritePath(port, command, e.getMessage())) {
                                written = true;
                                break;
                            }
                            // The probe has already recorded who owned the interface; now take it
                            // back and retry, rather than waiting for a write that cannot land.
                            reclaimInterfaces("write-refused");
                            if (System.currentTimeMillis() - retryStart > WRITE_RETRY_BUDGET_MS) {
                                break;
                            }
                            Thread.sleep(WRITE_RETRY_GAP_MS);
                        }
                    }

                    if (written) {
                        if (consecutiveWriteFailures > 0) {
                            log("USB write path recovered after " + consecutiveWriteFailures + " failures");
                            publishSimpleEvent("s4-write-recovered", false);
                        }
                        consecutiveWriteFailures = 0;
                        writePathStalled = false;
                    } else {
                        s4Protocol.abandonPoll();
                        consecutiveWriteFailures++;
                        String error = writeError == null ? "" : writeError.getMessage();
                        if (consecutiveWriteFailures <= 3
                                || consecutiveWriteFailures % WRITE_FAILURES_BEFORE_COOLDOWN == 0) {
                            publishWriteFailure(lastS4Command, error, consecutiveWriteFailures);
                        }
                        log("USB write refused on " + lastS4Command + " through a full second of "
                                + "retries (attempt " + consecutiveWriteFailures + "): " + error);
                        // No cooldown and no port teardown while the connection is alive. Both
                        // were here before, and they are what turned a sub-second blackout into
                        // the dead-then-spike gauges: a 1.5s pause, then a reopen with a 4s settle
                        // that cannot help - every probe showed the descriptor valid and the
                        // interface claimed - and which tore down the reader, fragmenting the
                        // pulse stream as well. Only a genuinely dead connection is reopened.
                        UsbDeviceConnection live = openConnection;
                        if (live == null || live.getFileDescriptor() < 0) {
                            log("USB connection is gone; reopening the serial port");
                            publishSimpleEvent("s4-port-reopen", true);
                            scheduleReopen();
                            break;
                        }
                        Thread.sleep(Math.min(600L, 100L * consecutiveWriteFailures));
                        continue;
                    }

                    S4Protocol.PollResult result = s4Protocol.awaitPollResult(RESPONSE_TIMEOUT_MS);
                    if (result == S4Protocol.PollResult.REJECTED) {
                        log("Monitor refused " + lastS4Command + "; trying a narrower read next");
                        publishS4MonitorError(lastS4Command);
                    }
                    // The S4 drops commands that arrive back to back; give it room to answer.
                    Thread.sleep(commandGapMs);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                protocolPolling.set(false);
                s4Protocol.abandonPoll();
            }
        }, "s4-polling");
        protocolWriterThread.start();
    }

    /** Retries the USB handshake; the monitor ignores it while the pipe is still settling. */
    private boolean sendStartCommand(UsbSerialPort port) throws InterruptedException {
        for (int attempt = 1; attempt <= START_COMMAND_ATTEMPTS; attempt++) {
            try {
                synchronized (ioLock) {
                    port.write(s4Protocol.startCommand(), WRITE_TIMEOUT_MS);
                }
                log("Sent S4 USB start command");
                return true;
            } catch (IOException e) {
                log("USB start command attempt " + attempt + " failed: " + e.getMessage());
                Thread.sleep(200L * attempt);
            }
        }
        return false;
    }

    /** Reopens the port from the UI thread; the poller thread is about to exit. */
    private void scheduleReopen() {
        if (!reopenScheduled.compareAndSet(false, true)) {
            return;
        }
        int attempt = reopenCount.incrementAndGet();
        if (attempt > MAX_REOPENS_PER_SESSION) {
            // Reopening is not clearing it. Stop touching the port: the reader still delivers
            // pulses, and only a physical reconnect resets the device from here.
            writePathStalled = true;
            log("Reopening is not clearing the write path. Unplug and reconnect the rower USB "
                    + "cable, then tap Open.");
            publishSimpleEvent("s4-reopen-limit", true);
            reopenScheduled.set(false);
            return;
        }
        long settleMs = REOPEN_SETTLE_BASE_MS * attempt;
        new Thread(() -> {
            try {
                Thread.sleep(settleMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                reopenScheduled.set(false);
                return;
            }
            runOnUiThread(() -> {
                try {
                    if (selectedDevice != null) {
                        openSelectedDevice();
                    }
                } finally {
                    reopenScheduled.set(false);
                }
            });
        }, "serial-reopen").start();
    }

    private void startRawUsbReader(UsbDeviceConnection connection, UsbEndpoint endpoint) {
        reading.set(true);
        readerThread = new Thread(() -> {
            byte[] buffer = new byte[Math.max(64, endpoint.getMaxPacketSize())];
            log("Raw USB reader started");
            publishSimpleEvent("raw-usb-reader-started", false);
            while (reading.get()) {
                int count = connection.bulkTransfer(endpoint, buffer, buffer.length, 1000);
                if (count > 0) {
                    logBytes("USB", buffer, count);
                } else if (count < 0) {
                    log("Raw USB read returned " + count + "; retrying");
                    publishSimpleEvent("raw-usb-read-empty", false);
                }
            }
            log("Raw USB reader stopped");
            publishSimpleEvent("raw-usb-reader-stopped", false);
        }, "raw-usb-reader");
        readerThread.start();
    }

    private void closeCurrentConnection() {
        reading.set(false);
        protocolPolling.set(false);
        statusHeartbeatRunning.set(false);
        s4Protocol.abandonPoll();

        if (statusHeartbeatThread != null) {
            try {
                statusHeartbeatThread.join(400);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            statusHeartbeatThread = null;
        }

        if (protocolWriterThread != null) {
            try {
                protocolWriterThread.join(400);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            protocolWriterThread = null;
        }

        if (readerThread != null) {
            try {
                readerThread.join(400);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            readerThread = null;
        }

        if (openSerialPort != null) {
            try {
                synchronized (ioLock) {
                    openSerialPort.write(s4Protocol.exitCommand(), 250);
                }
            } catch (IOException ignored) {
            }
            safeClose(openSerialPort);
            openSerialPort = null;
        }

        dataInterface = null;
        controlInterface = null;
        if (openConnection != null && claimedInterface != null) {
            openConnection.releaseInterface(claimedInterface);
            claimedInterface = null;
        }

        if (openConnection != null) {
            openConnection.close();
            openConnection = null;
            log("USB connection closed");
            publishSimpleEvent("connection-closed", true);
        }
    }

    private void confirmExit() {
        int pending = uploadQueue.size();
        String message = isSerialOpen()
                ? "The rower is still connected" + (pending > 0
                        ? " and " + pending + " event(s) have not reached the laptop yet." : ".")
                        + "\n\nExit anyway?"
                : "Exit the diagnostic app?";
        new AlertDialog.Builder(this)
                .setTitle("Exit diagnostic?")
                .setMessage(message)
                .setNegativeButton("Cancel", (dialog, which) -> dialog.dismiss())
                .setPositiveButton("Exit", (dialog, which) -> exitApp())
                .show();
    }

    /** Back should not kill a running capture without asking either. */
    @Override
    public void onBackPressed() {
        if (diagnosticsOpen) {
            setDiagnosticsOpen(false);
            return;
        }
        if (gameInfoSheet != null) {
            closeGameInfo();
            return;
        }
        // The history screen closes an open session detail on the first press, and leaves on the next.
        if (historyView != null && historyView.getParent() != null && historyView.onBackPressed()) {
            return;
        }
        if (screenHost.getChildCount() > 0 && screenHost.getChildAt(0) != homeScreen) {
            showHome();
            return;
        }
        confirmExit();
    }

    private void exitApp() {
        if (handleSensor != null) {
            handleSensor.stop();
        }
        if (heartSensor != null) {
            heartSensor.stop();
        }
        if (currentGame != null) {
            publishGamePerf(currentGame); // exiting from inside a game skips showScreen
        }
        saveLastSession();
        // Same path as last.session: bank the row, then hand the whole store to the laptop if it
        // happens to be on. Neither can block the exit - the post runs on its own thread.
        endSession(false);
        commitJourney();
        saveProgress();
        backupToLaptop(true);
        publishSimpleEvent("app-exit-requested", true);
        closeCurrentConnection();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            finishAndRemoveTask();
        } else {
            finish();
        }
    }

    private void sendSnapshot(String reason, boolean force) {
        try {
            JSONArray deviceArray = new JSONArray();
            for (UsbDevice device : devices) {
                deviceArray.put(deviceToJson(device));
            }
            JSONObject payload = new JSONObject();
            payload.put("reason", reason);
            payload.put("deviceCount", devices.size());
            payload.put("selectedDeviceId", selectedDevice == null ? JSONObject.NULL : selectedDevice.getDeviceId());
            payload.put("devices", deviceArray);
            publishEvent("usb-snapshot", payload, force);
        } catch (JSONException e) {
            setUploadStatus("Snapshot failed: " + e.getMessage());
        }
    }

    private void publishDeviceEvent(String type, UsbDevice device, boolean force) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("device", deviceIdentity(device));
            publishEvent(type, payload, force);
        } catch (JSONException e) {
            setUploadStatus("Event failed: " + e.getMessage());
        }
    }

    /** Short device identity for routine events; {@link #deviceToJson} is for snapshots only. */
    private JSONObject deviceIdentity(UsbDevice device) throws JSONException {
        JSONObject object = new JSONObject();
        if (device == null) {
            return object;
        }
        object.put("deviceId", device.getDeviceId());
        object.put("friendlyName", friendlyDeviceName(device));
        object.put("vidPid", hex4(device.getVendorId()) + ":" + hex4(device.getProductId()));
        object.put("hasPermission", usbManager.hasPermission(device));
        return object;
    }

    private void publishErrorEvent(String type, String error, boolean force) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("error", error == null ? "" : error);
            publishEvent(type, payload, force);
        } catch (JSONException e) {
            setUploadStatus("Event failed: " + e.getMessage());
        }
    }

    private void publishSimpleEvent(String type, boolean force) {
        try {
            publishEvent(type, new JSONObject(), force);
        } catch (JSONException e) {
            setUploadStatus("Event failed: " + e.getMessage());
        }
    }

    private void publishRawBytes(String prefix, byte[] bytes) {
        if (!autoUpload) {
            return;
        }
        try {
            JSONObject payload = new JSONObject();
            payload.put("source", prefix);
            payload.put("count", bytes.length);
            payload.put("hex", toHex(bytes));
            payload.put("ascii", toPrintableAscii(bytes));
            publishEvent("raw-bytes", payload, false);
        } catch (JSONException e) {
            setUploadStatus("Raw upload failed: " + e.getMessage());
        }
    }

    private void handleS4Packet(String packet, S4Protocol.Status status) {
        updateRowingStatus(status, false);
        long now = System.currentTimeMillis();
        if (now - lastRowingStatusUploadMs < 120) {
            return;
        }
        lastRowingStatusUploadMs = now;
        publishRowingStatus(status, false);
    }

    private void publishRowingStatus(S4Protocol.Status status, boolean heartbeat) {
        if (!autoUpload) {
            return;
        }
        try {
            JSONObject payload = rowingStatusToJson(status);
            payload.put("packet", status.lastPacket);
            payload.put("heartbeat", heartbeat);
            publishEvent("rowing-status", payload, false);
        } catch (JSONException e) {
            setUploadStatus("Rowing status upload failed: " + e.getMessage());
        }
    }

    private void publishS4MonitorError(String command) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("lastCommand", command);
            payload.put("retiredFieldCount", s4Protocol.retiredFieldCount());
            publishEvent("s4-monitor-error", payload, false);
        } catch (JSONException e) {
            setUploadStatus("S4 error upload failed: " + e.getMessage());
        }
    }

    /**
     * Ask the USB stack what is actually failing, rather than guessing a sixth time.
     *
     * <p>On 2026-09-13 the write path failed with rc=-1 after 0msec on every open, and five
     * theories were refuted by experiment: the build, relaunch timing, pulse load, the cable and
     * monitor state, and Ergatta holding the device. The USB descriptors were identical to the
     * morning session that worked, and so was every saved preference. This probe replaces theory
     * with four direct questions, asked at the moment a write fails:
     *
     * <ol>
     *   <li>Is the connection's file descriptor still valid?</li>
     *   <li>Does a raw bulkTransfer to the same endpoint work when the driver's write() did not?
     *       If so, the driver's own state is the fault and USB is fine.</li>
     *   <li>Does CLEAR_FEATURE(ENDPOINT_HALT) followed by a retry work? A stalled bulk OUT
     *       endpoint fails instantly and stays stalled until cleared - which fits rc=-1 at 0msec
     *       exactly. Every USB device must accept this request; it is what the Linux kernel
     *       itself does on a stalled pipe, and it changes nothing on the monitor.</li>
     *   <li>Is the data interface still claimable?</li>
     * </ol>
     *
     * <p>If clearing the halt recovers the write, it is repeated on every later failure instead of
     * tearing the port down - so this can be the fix and not just the diagnosis. Rate-limited,
     * because it holds the I/O lock for up to three short timeouts.
     *
     * @return true if the write went through
     */
    private boolean probeWritePath(UsbSerialPort port, String command, String driverError) {
        UsbDeviceConnection connection = openConnection;
        UsbEndpoint endpoint;
        try {
            endpoint = port.getWriteEndpoint();
        } catch (RuntimeException e) {
            endpoint = null;
        }
        if (connection == null || endpoint == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        boolean report = probesThisSession < MAX_PROBES_PER_SESSION
                && now - lastProbeMs > PROBE_EVERY_MS;
        if (!report && !clearHaltRecovers) {
            return false;
        }
        byte[] bytes = command.getBytes(StandardCharsets.US_ASCII);
        int fd = connection.getFileDescriptor();
        int direct;
        int clear = Integer.MIN_VALUE;
        int afterClear = Integer.MIN_VALUE;
        boolean ownershipChecked = false;
        boolean stillOurs = false;
        synchronized (ioLock) {
            direct = connection.bulkTransfer(endpoint, bytes, bytes.length, PROBE_TIMEOUT_MS);
            if (direct < 0) {
                // requestType 0x02: host-to-device, standard, recipient endpoint.
                // request 0x01 CLEAR_FEATURE, value 0 ENDPOINT_HALT, index = endpoint address.
                clear = connection.controlTransfer(0x02, 0x01, 0x00, endpoint.getAddress(),
                        null, 0, PROBE_TIMEOUT_MS);
                afterClear = connection.bulkTransfer(endpoint, bytes, bytes.length, PROBE_TIMEOUT_MS);
            }
            if (report && dataInterface != null) {
                // Non-forcing, and that is the whole point. claimInterface(iface, false) succeeds
                // when this process still owns the interface and fails when another process has
                // taken it - so it answers "is something else holding the rower?" without taking
                // it back. The forcing variant this replaces answered true every time precisely
                // because it steals, which told us nothing. Changes nothing for any other app.
                ownershipChecked = true;
                stillOurs = connection.claimInterface(dataInterface, false);
            }
            // No claimInterface(force=true) here any more. It answered "claimed" all 18 times it
            // ran, so it had nothing left to tell us, and a forced claim can disrupt transfers
            // already in flight on the interface. Every one of the five mid-row pulse dropouts
            // seen on 3.9.1 contained a probe - suggestive rather than proven, since no rowing
            // happened after the probes ran out - so the invasive part goes, and a controlled
            // 15-stroke row on 3.9.2 settles whether it was the cause.
        }
        boolean recovered = direct >= 0 || afterClear >= 0;
        if (direct < 0 && afterClear >= 0) {
            clearHaltRecovers = true;
        }
        if (report) {
            lastProbeMs = now;
            probesThisSession++;
            try {
                JSONObject payload = new JSONObject();
                payload.put("command", command.trim());
                payload.put("driverError", driverError == null ? "" : driverError);
                payload.put("fileDescriptor", fd);
                payload.put("endpointAddress", String.format(Locale.US, "0x%02X", endpoint.getAddress()));
                payload.put("endpointMaxPacket", endpoint.getMaxPacketSize());
                payload.put("rawBulkTransferRc", direct);
                payload.put("clearHaltRc", clear == Integer.MIN_VALUE ? JSONObject.NULL : clear);
                payload.put("afterClearHaltRc", afterClear == Integer.MIN_VALUE ? JSONObject.NULL : afterClear);
                payload.put("interfaceStillOurs", ownershipChecked ? stillOurs : JSONObject.NULL);
                // Both directions died together on 3.9.2 - reads 2.9s after open, writes at 2.68s
                // median - so record how long the reader has been silent at this moment too.
                payload.put("msSinceLastPacket", s4Protocol.snapshot().lastPacketAgeMs);
                payload.put("recovered", recovered);
                payload.put("verdict", ownershipChecked && !stillOurs
                        ? "interface-taken: another process owns the rower's interface"
                        : direct >= 0
                        ? "driver-state: raw transfer works, driver write does not"
                        : afterClear >= 0
                                ? "endpoint-halt: clearing the halt recovers it"
                                : fd < 0 ? "connection-dead: file descriptor invalid"
                                        : "unrecovered: raw transfer and halt-clear both fail");
                publishEvent("s4-write-probe", payload, true);
            } catch (JSONException e) {
                setUploadStatus("Probe report failed: " + e.getMessage());
            }
        }
        return recovered;
    }

    private void publishWriteFailure(String command, String error, int attempt) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("command", command);
            payload.put("error", error == null ? "" : error);
            payload.put("consecutiveFailures", attempt);
            publishEvent("s4-write-failed", payload, false);
        } catch (JSONException e) {
            setUploadStatus("Write failure upload failed: " + e.getMessage());
        }
    }

    private JSONObject rowingStatusToJson(S4Protocol.Status status) throws JSONException {
        JSONObject payload = new JSONObject();
        payload.put("monitorConnected", status.monitorConnected);
        payload.put("rowing", status.rowing);
        payload.put("elapsedSeconds", status.elapsedSeconds);
        payload.put("distanceMeters", status.distanceMeters);
        payload.put("strokes", status.strokes);
        payload.put("strokeRate", status.strokeRate);
        payload.put("watts", status.watts);
        payload.put("heartRate", status.heartRate);
        payload.put("paceSecondsPer500m", status.paceSecondsPer500m);
        payload.put("strokeRateRaw", status.strokeRateRaw);
        payload.put("displayDistanceMeters", status.displayDistanceMeters);
        payload.put("strokeAvgTimeRaw", status.strokeAvgTimeRaw);
        payload.put("instantSpeedMps", Math.round(status.instantSpeedMps * 100) / 100.0);
        payload.put("derivedDistanceMeters", status.derivedDistanceMeters);
        payload.put("lastPacket", status.lastPacket);
        payload.put("lastPacketAgeMs", status.lastPacketAgeMs);
        payload.put("lastCommand", lastS4Command);
        payload.put("retiredFieldCount", s4Protocol.retiredFieldCount());
        payload.put("packetsSeen", status.packetsSeen);
        payload.put("pulsesSeen", status.pulsesSeen);
        payload.put("pulseHz", Math.round(status.pulseHz * 100) / 100.0);
        payload.put("lastPulseValue", status.lastPulseValue);
        payload.put("flywheelMoving", status.flywheelMoving);
        if (speedGauge != null) {
            // What the needle is actually showing, so the coast can be verified from the capture
            // instead of reasoned about.
            payload.put("gaugeShown", Math.round(speedGauge.shownValue() * 100) / 100.0);
            payload.put("gaugeCoasting", speedGauge.isCoasting());
            payload.put("driving", status.stillRowing);
            payload.put("speedUnchangedMs", Math.min(status.speedUnchangedMs, 99999));
        }
        payload.put("waterSpeedMps", Math.round(status.waterSpeedMps * 100) / 100.0);
        payload.put("fields", new JSONArray(s4Protocol.fieldReport()));
        payload.put("droppedUploads", droppedUploads);
        payload.put("commandGapMs", commandGapMs);
        payload.put("pulseEffort", Math.round(status.pulseEffort * 100) / 100.0);
        payload.put("pulseStrokes", status.pulseStrokes);
        payload.put("coastDrag", coastDrag);
        payload.put("screen", currentGame != null ? currentGame.getClass().getSimpleName()
                : screenHost != null && screenHost.getChildCount() > 0
                        && screenHost.getChildAt(0) == instrumentsScreen ? "instruments" : "home");
        return payload;
    }

    private void updateRowingStatus(S4Protocol.Status status, boolean force) {
        long now = System.currentTimeMillis();
        // A new stroke never waits its turn: it is what a game answers to.
        boolean stroke = status.meter.strokes != lastUiStrokes;
        if (!force && !stroke && now - lastUiUpdateMs < UI_REFRESH_MS) {
            return;
        }
        lastUiStrokes = status.meter.strokes;
        lastUiUpdateMs = now;
        runOnUiThread(() -> {
            lastStatus = status;
            boolean rowing = status.rowing;
            stateChip.setText(status.monitorConnected ? (rowing ? "ROWING" : "READY") : "WAITING");
            stateChip.setTextColor(getColorCompat(status.monitorConnected
                    ? (rowing ? R.color.primary : R.color.text_primary)
                    : R.color.text_faint));

            // Time and stroke count are exact counters: step them, never interpolate. They are
            // the session's (3.25.0), so this screen agrees with its own END SESSION button and
            // with the strip in every game; with no session running they read zero, the way a
            // monitor does before the first stroke. They used to be the S4's lifetime counters.
            boolean live = sessionActive && recorder != null;
            elapsedValue.setText(formatElapsed(live ? Math.round(recorder.seconds()) : 0));
            strokesValue.setText(String.valueOf(live ? recorder.strokes() : 0));
            // Measured from the paddle's pulses (see PulseMeter); "~" until the load-scale test.
            boolean measured = status.meter.source == PulseMeter.EnergySource.PULSES_CALIBRATED;
            kcalValue.setText((measured ? "" : "~") + Math.round(status.meter.kcal()));
            workValue.setText(Math.round(status.meter.workJoules / 1000.0) + " kJ");

            targetDistance = live ? recorder.metres() : 0;
            targetPace = status.paceSecondsPer500m;
            targetWatts = status.watts;
            // Averaged: a lone 19 among 25s made the needle drop as if a stroke had not
            // counted. The raw value stays in diagnostics and in the memory map.
            targetRate = status.strokeRateAverage;

            // Coast once strokes stop, not when power dips: watts reads zero between strokes
            // (27% of mid-row samples), and the paddle keeps turning long after you let go.
            // Between strokes the paddle is already slowing, so the needle should be falling even
            // while the session continues. Driving means a stroke is actively pushing the wheel:
            // the reading rose, or it changed within the last stroke period.
            boolean driving = status.stillRowing && status.speedUnchangedMs < 1200;
            // The pulse stream arrives at 40Hz unsolicited, so it is the one signal that keeps
            // working when the write path is refused. When memory reads have gone stale but the
            // flywheel is clearly turning, drive the instruments from it rather than showing a
            // frozen needle - a held value is the one thing this project must never display.
            boolean readsStale = status.speedUnchangedMs > 4000;
            boolean pulseAlive = status.flywheelMoving && status.pulseEffort > 0.02;
            boolean onPulses = readsStale && pulseAlive;
            if (onPulses) {
                driving = true;
            }
            trackJourney(status);
            // After trackJourney: sessionMetres() is what it has just updated.
            long strokeMsBefore = sessionLastStrokeMs;
            feedRecorder(status);
            noteRowerActivity(status, strokeMsBefore);
            if (gameStrip != null && currentGame != null) {
                gameStrip.update(status, currentGame.boatSpeed());
            }
            if (currentGame != null) {
                currentGame.onStatus(status, driving);
            }
            // Pxx is not calibrated speed (r = +0.24 per sample), so it is scaled onto the
            // dial only to show motion and shape, never presented as a measurement.
            float shownSpeed = onPulses
                    ? (float) (0.8 + status.pulseEffort * 3.6)
                    : (float) status.waterSpeedMps;
            // Pulses stopping means the paddle really has stopped: finish the coast promptly
            // rather than leave a needle hovering above zero.
            speedGauge.setPaddleTurning(status.flywheelMoving);
            powerGauge.setPaddleTurning(status.flywheelMoving);
            paddleView.setPaddleTurning(status.flywheelMoving);
            speedGauge.setValue(shownSpeed, driving);
            powerGauge.setValue(status.watts, driving);
            rateGauge.setValue(status.strokeRateAverage, driving);

            powerBar.setValue(status.watts, status.watts + " W");
            rateBar.setValue(status.strokeRateAverage, status.strokeRateAverage + " spm");

            paddleView.setSpeed(onPulses ? shownSpeed : status.waterSpeedMps, driving);
            strokeShapeView.update(status.meter);
            onGaugeStroke(status);
            trackPiece(status);
            if (gaugeCoach != null && gaugeCoach.isShown()) {
                // Only while the gauges are the screen: showScreen detaches this stack, and a
                // detached coach would go on banking a 500 m record and arming a warm-up offer
                // out of a game the rower is actually playing.
                // The eased tile figures, not the raw poll: the coach judges what is on screen.
                gaugeCoach.onStatus(status, shownPace, shownWatts);
            }
            shuffleScoreStatus(status);
            PulseMeter.Stroke artStroke = status.meter.lastStroke;
            if (artStroke != null && artStroke != lastArtStroke && sessionStrokes.size() < 4000) {
                lastArtStroke = artStroke;
                float power = !Double.isNaN(artStroke.averagePowerW) ? (float) artStroke.averagePowerW : status.watts;
                sessionStrokes.add(new float[]{power, (float) status.strokeRatePrecise});
            }

            connectionBanner.setText(connectionSummary(status));
            connectionBanner.setTextColor(getColorCompat(status.monitorConnected
                    ? R.color.text_secondary
                    : R.color.warn));

            if (diagnosticsOpen) {
                s4StatusValue.setText("Latest packet: " + fallback(status.lastPacket)
                        + "\nPacket age: " + formatAge(status.lastPacketAgeMs)
                        + "\nLast command: " + fallback(lastS4Command)
                        + "\nPackets " + status.packetsSeen + " | pulses " + status.pulsesSeen
                        + " | retired " + s4Protocol.retiredFieldCount()
                        + "\n" + joinLines(s4Protocol.fieldReport()));
            }
        });
    }

    /**
     * Eases the numeric tiles toward their latest readings at display rate.
     *
     * <p>Addresses refresh roughly once a second, so writing them straight to the tiles made the
     * numbers jump. Rising values track quickly; falling ones ease off, matching the gauges.
     */
    private void startTileAnimator() {
        uiTicker.post(new Runnable() {
            @Override
            public void run() {
                // Trace the needle, not the poll: 5Hz of the coasted value shows each stroke's
                // rise and run, where per-poll sampling would draw a once-a-second staircase.
                // One profile sample a second, only while strokes are actually being taken.
                if (tickCount % 30 == 0 && lastStatus != null && lastStatus.stillRowing) {
                    profile.sample(lastStatus.watts, lastStatus.waterSpeedMps, lastStatus.strokeRatePrecise);
                }
                if (tickCount % 30 == 0) {
                    logProgressSecond();
                    shuffleTick();
                    maybeStartAttract();
                    if (gaugeCoach != null) {
                        long day = RegattaGame.today();
                        gaugeCoach.setWeek(progress.weekMinutes(day), progress.goalMinutes(),
                                progress.streak(day));
                    }
                }
                if (tickCount % 1800 == 0 && tickCount > 0) {
                    commitJourney();
                    saveMeasuredCalibration();
                    commitProfile(10.0);
                    saveProgress();
                }
                if (gameStrip != null && currentGame != null) {
                    // The strip is the session's: one clock, one distance and one stroke count
                    // from START SESSION to END, carried across every game in between - including
                    // every SHUFFLE deal, which is why the old shuffle carry is no longer needed.
                    boolean live = sessionActive && recorder != null;
                    gameStrip.setClock(live ? recorderSeconds : 0,
                            live && lastStatus != null && lastStatus.stillRowing, live);
                    gameStrip.setSession(live ? Math.round(recorder.metres()) : 0,
                            live ? recorder.strokes() : 0);
                }
                refreshSessionChips(false);
                if (sparkline != null && ++tickCount % 6 == 0) {
                    sparkline.addSample(speedGauge.shownValue(), Math.round(shownWatts));
                }
                shownDistance = ease(shownDistance, targetDistance, 0.16f);
                shownPace = ease(shownPace, targetPace, 0.12f);
                shownWatts = ease(shownWatts, targetWatts, 0.18f);
                shownRate = ease(shownRate, targetRate, 0.18f);

                if (speedGauge != null && sparkline != null) {
                    boolean rowingNow = lastStatus != null && lastStatus.stillRowing && lastCatchMs > 0;
                    speedGauge.setGhost(rowingNow
                            ? sparkline.bestGlideAt((System.currentTimeMillis() - lastCatchMs) / 1000f)
                            : Float.NaN);
                    applyPaceTarget();
                }
                if (distanceValue != null) {
                    distanceValue.setText(Math.round(shownDistance) + " m");
                    paceValue.setText(formatPace(Math.round(shownPace)));
                    wattsValue.setText(Math.round(shownWatts) + " W");
                    strokeRateValue.setText(String.valueOf(Math.round(shownRate)));
                }
                if (controllerView != null && diagnosticsOpen) {
                    controllerView.setText(controllerLine());
                    handleView.setText(handleLine());
                }
                uiTicker.postDelayed(this, 33);
            }
        });
    }

    private static float ease(float shown, float target, float rising) {
        // Fall away more gently than values climb, so a hard effort reads instantly but the
        // wind-down stays legible.
        float rate = target > shown ? rising : rising * 0.35f;
        float next = shown + (target - shown) * rate;
        return Math.abs(target - next) < 0.05f ? target : next;
    }

    private String connectionSummary(S4Protocol.Status status) {
        if (!status.monitorConnected) {
            return "Waiting for the S4 monitor. Open the USB connection in diagnostics.";
        }
        if (writePathStalled) {
            return "Reading pulses only - the monitor is refusing commands. "
                    + "Unplug and reconnect the rower USB cable to clear it.";
        }
        return String.format(Locale.US,
                "Monitor live - %d packets, %d pulses, water %.1f m/s",
                status.packetsSeen, status.pulsesSeen, status.waterSpeedMps);
    }

    private void startStatusHeartbeat() {
        if (!statusHeartbeatRunning.compareAndSet(false, true)) {
            return;
        }
        statusHeartbeatThread = new Thread(() -> {
            while (statusHeartbeatRunning.get()) {
                try {
                    Thread.sleep(1000);
                    S4Protocol.Status snapshot = s4Protocol.snapshot();
                    updateRowingStatus(snapshot, true);
                    publishRowingStatus(snapshot, true);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }, "status-heartbeat");
        statusHeartbeatThread.start();
    }

    /**
     * The last two minutes of a session as the paddle's raw 25 ms counts, to the laptop only: real
     * strokes to replay the catch detector against, where until now there was only a simulated rower.
     */
    private void publishPulseTrace(int strokes) {
        if (strokes < 20 || demoRower != null) {
            return;
        }
        try {
            JSONObject payload = new JSONObject();
            payload.put("strokes", strokes);
            payload.put("catchDelayMs", Math.round(s4Protocol.meter().meanCatchDelay() * 1000));
            payload.put("dragPerInertia", s4Protocol.meter().reading(System.currentTimeMillis()).dragPerInertia);
            payload.put("pulses", s4Protocol.meter().pulseLogHex());
            publishEvent("pulse-trace", payload, true);
        } catch (JSONException e) {
            log("Pulse trace not sent: " + e.getMessage());
        }
    }

    /**
     * Frame timing for the game being closed, sent as a forced {@code game-perf} event so it
     * reaches the laptop with streaming off. This is the only way to know how a game runs on the
     * tablet itself - the emulator draws in software and cannot tell. Read it with
     * tools/perf-report.py.
     */
    private void publishGamePerf(GameView game) {
        try {
            JSONObject payload = game.perfReport();
            if (payload != null) {
                FrameStats.addTo(payload);
                publishEvent("game-perf", payload, true);
            }
            FrameStats.disarm();
        } catch (Exception e) {
            log("Frame timing not sent: " + e.getMessage());
        }
    }

    private void publishEvent(String type, JSONObject payload, boolean force) throws JSONException {
        if (!force && !autoUpload) {
            return;
        }

        if (TextUtils.isEmpty(serverUrl)) {
            setUploadStatus("Laptop upload: finding laptop");
            discoverLaptop();
            return;
        }

        JSONObject event = new JSONObject();
        event.put("type", type);
        event.put("clientTimeMs", System.currentTimeMillis());
        event.put("appVersion", BuildConfig.VERSION_NAME);
        event.put("androidSdk", Build.VERSION.SDK_INT);
        event.put("deviceModel", Build.MANUFACTURER + " " + Build.MODEL);
        event.put("payload", payload);

        if (!uploadQueue.offer(event.toString())) {
            // Full queue means the laptop is unreachable or slow. Shed the oldest sample so live
            // data keeps flowing rather than backing up behind stale history.
            uploadQueue.poll();
            uploadQueue.offer(event.toString());
            droppedUploads++;
        }
    }

    private void startUploader() {
        if (!uploading.compareAndSet(false, true)) {
            return;
        }
        uploadThread = new Thread(() -> {
            while (uploading.get()) {
                String body;
                try {
                    body = uploadQueue.take();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
                String url = serverUrl;
                if (TextUtils.isEmpty(url)) {
                    continue;
                }
                postJson(url + "/api/event", body);
            }
        }, "dashboard-uploader");
        uploadThread.setDaemon(true);
        uploadThread.start();
    }

    private void stopUploader() {
        uploading.set(false);
        if (uploadThread != null) {
            uploadThread.interrupt();
            uploadThread = null;
        }
    }

    private void postJson(String endpoint, String body) {
        HttpURLConnection connection = null;
        try {
            byte[] data = body.getBytes(StandardCharsets.UTF_8);
            URL url = new URL(endpoint);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(2500);
            connection.setReadTimeout(2500);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            connection.setFixedLengthStreamingMode(data.length);
            connection.setDoOutput(true);
            OutputStream outputStream = connection.getOutputStream();
            outputStream.write(data);
            outputStream.close();
            int code = connection.getResponseCode();
            setUploadStatus("Laptop upload: " + code
                    + (droppedUploads > 0 ? " (" + droppedUploads + " dropped)" : "")
                    + " | queue " + uploadQueue.size());
        } catch (IOException e) {
            setUploadStatus("Laptop upload failed: " + e.getMessage());
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static final long COMIC_SYNC_MS = 60L * 60L * 1000L;
    private long lastComicSyncMs;

    /** Fetch new COMICS issues from the laptop; reports a forced comic-sync event. */
    private void syncComics(String url) {
        lastComicSyncMs = android.os.SystemClock.elapsedRealtime();
        ComicLibrary.syncSoon(this, url, (type, payload) -> runOnUiThread(() -> {
            try {
                publishEvent(type, payload, true);
            } catch (JSONException ignored) {
                // reporting only
            }
        }));
    }

    private void discoverLaptop() {
        if (!discovering.compareAndSet(false, true)) {
            return;
        }

        setUploadStatus("Laptop upload: finding laptop");
        new Thread(() -> {
            DatagramSocket socket = null;
            try {
                socket = new DatagramSocket();
                socket.setBroadcast(true);
                socket.setSoTimeout(1800);

                byte[] requestBytes = DISCOVERY_REQUEST.getBytes(StandardCharsets.UTF_8);
                for (InetAddress address : discoveryBroadcastAddresses()) {
                    DatagramPacket request = new DatagramPacket(
                            requestBytes,
                            requestBytes.length,
                            address,
                            DISCOVERY_PORT);
                    socket.send(request);
                }

                byte[] responseBytes = new byte[512];
                DatagramPacket response = new DatagramPacket(responseBytes, responseBytes.length);
                socket.receive(response);
                String message = new String(
                        response.getData(),
                        response.getOffset(),
                        response.getLength(),
                        StandardCharsets.UTF_8).trim();

                if (!message.startsWith(DISCOVERY_RESPONSE)) {
                    throw new IOException("unexpected discovery response");
                }

                String discoveredUrl = normalizedServerUrl(message.substring(DISCOVERY_RESPONSE.length()));
                if (!discoveredUrl.startsWith("http://") && !discoveredUrl.startsWith("https://")) {
                    throw new IOException("invalid dashboard URL");
                }

                serverUrl = discoveredUrl;
                saveServerUrl(discoveredUrl);
                runOnUiThread(() -> serverUrlInput.setText(discoveredUrl));
                log("Found laptop dashboard at " + discoveredUrl);
                publishSimpleEvent("laptop-discovered", true);
                runOnUiThread(this::publishCapabilities);
                sendSnapshot("laptop-discovered", true);
                runOnUiThread(() -> syncGist("laptop"));
                syncComics(discoveredUrl);
                if (updater != null) {
                    updater.checkSoon(discoveredUrl);
                }
            } catch (SocketTimeoutException e) {
                if (TextUtils.isEmpty(serverUrl)) {
                    setUploadStatus("Laptop upload: laptop not found");
                } else {
                    setUploadStatus("Laptop upload: using " + serverUrl);
                    // No broadcast reply, but uploads still go to the saved address - so new
                    // comics should come from it too (the emulator never hears a reply).
                    syncComics(serverUrl);
                    if (updater != null) {
                        updater.checkSoon(serverUrl);
                    }
                }
            } catch (IOException e) {
                setUploadStatus("Laptop discovery failed: " + e.getMessage());
            } finally {
                if (socket != null) {
                    socket.close();
                }
                discovering.set(false);
            }
        }, "laptop-discovery").start();
    }

    private Set<InetAddress> discoveryBroadcastAddresses() throws IOException {
        Set<InetAddress> addresses = new LinkedHashSet<>();
        addresses.add(InetAddress.getByName("255.255.255.255"));

        WifiManager wifiManager = (WifiManager) getApplicationContext()
                .getSystemService(Context.WIFI_SERVICE);
        DhcpInfo dhcp = wifiManager == null ? null : wifiManager.getDhcpInfo();
        if (dhcp != null && dhcp.ipAddress != 0 && dhcp.netmask != 0) {
            int broadcast = (dhcp.ipAddress & dhcp.netmask) | ~dhcp.netmask;
            byte[] addressBytes = new byte[] {
                    (byte) (broadcast & 0xFF),
                    (byte) ((broadcast >> 8) & 0xFF),
                    (byte) ((broadcast >> 16) & 0xFF),
                    (byte) ((broadcast >> 24) & 0xFF)
            };
            addresses.add(InetAddress.getByAddress(addressBytes));
        }
        return addresses;
    }

    private void saveServerUrl(String value) {
        if (TextUtils.isEmpty(value)) {
            return;
        }
        SharedPreferences preferences = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        preferences.edit().putString(PREF_SERVER_URL, value).apply();
    }

    private JSONObject deviceToJson(UsbDevice device) throws JSONException {
        JSONObject object = new JSONObject();
        object.put("deviceId", device.getDeviceId());
        object.put("deviceName", device.getDeviceName());
        object.put("friendlyName", friendlyDeviceName(device));
        object.put("vendorId", device.getVendorId());
        object.put("vendorIdHex", hex4(device.getVendorId()));
        object.put("productId", device.getProductId());
        object.put("productIdHex", hex4(device.getProductId()));
        object.put("deviceClass", usbClassName(device.getDeviceClass()));
        object.put("deviceSubclass", device.getDeviceSubclass());
        object.put("deviceProtocol", device.getDeviceProtocol());
        object.put("hasPermission", usbManager.hasPermission(device));
        object.put("manufacturerName", fallback(safeUsbString(() -> device.getManufacturerName())));
        object.put("productName", fallback(safeUsbString(() -> device.getProductName())));
        object.put("serialNumber", fallback(safeUsbString(() -> device.getSerialNumber())));

        UsbSerialDriver driver = UsbSerialProber.getDefaultProber().probeDevice(device);
        object.put("serialDriver", driver == null ? JSONObject.NULL : driver.getClass().getSimpleName());

        JSONArray interfaces = new JSONArray();
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface usbInterface = device.getInterface(i);
            JSONObject iface = new JSONObject();
            iface.put("index", i);
            iface.put("id", usbInterface.getId());
            iface.put("className", usbClassName(usbInterface.getInterfaceClass()));
            iface.put("classCode", usbInterface.getInterfaceClass());
            iface.put("subclass", usbInterface.getInterfaceSubclass());
            iface.put("protocol", usbInterface.getInterfaceProtocol());

            JSONArray endpoints = new JSONArray();
            for (int e = 0; e < usbInterface.getEndpointCount(); e++) {
                UsbEndpoint endpoint = usbInterface.getEndpoint(e);
                JSONObject ep = new JSONObject();
                ep.put("index", e);
                ep.put("address", endpoint.getAddress());
                ep.put("addressHex", hex2(endpoint.getAddress()));
                ep.put("direction", endpoint.getDirection() == UsbConstants.USB_DIR_IN ? "IN" : "OUT");
                ep.put("type", endpointTypeName(endpoint.getType()));
                ep.put("maxPacketSize", endpoint.getMaxPacketSize());
                endpoints.put(ep);
            }
            iface.put("endpoints", endpoints);
            interfaces.put(iface);
        }
        object.put("interfaces", interfaces);
        return object;
    }

    private String deviceSummary(UsbDevice device) {
        return friendlyDeviceName(device)
                + "  VID:PID "
                + hex4(device.getVendorId())
                + ":"
                + hex4(device.getProductId())
                + "  permission "
                + (usbManager.hasPermission(device) ? "yes" : "no");
    }

    private String deviceDetails(UsbDevice device) {
        List<String> lines = new ArrayList<>();
        lines.add("deviceName=" + device.getDeviceName()
                + " id=" + device.getDeviceId()
                + " class=" + usbClassName(device.getDeviceClass())
                + "/" + device.getDeviceSubclass()
                + "/" + device.getDeviceProtocol());

        String manufacturer = safeUsbString(() -> device.getManufacturerName());
        String product = safeUsbString(() -> device.getProductName());
        String serial = safeUsbString(() -> device.getSerialNumber());
        if (!TextUtils.isEmpty(manufacturer) || !TextUtils.isEmpty(product) || !TextUtils.isEmpty(serial)) {
            lines.add("strings manufacturer=" + fallback(manufacturer)
                    + " product=" + fallback(product)
                    + " serial=" + fallback(serial));
        }

        UsbSerialDriver driver = UsbSerialProber.getDefaultProber().probeDevice(device);
        lines.add("serialDriver=" + (driver == null ? "none detected" : driver.getClass().getSimpleName()));

        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface usbInterface = device.getInterface(i);
            lines.add("interface " + i
                    + " id=" + usbInterface.getId()
                    + " class=" + usbClassName(usbInterface.getInterfaceClass())
                    + "/" + usbInterface.getInterfaceSubclass()
                    + "/" + usbInterface.getInterfaceProtocol()
                    + " endpoints=" + usbInterface.getEndpointCount());

            for (int e = 0; e < usbInterface.getEndpointCount(); e++) {
                UsbEndpoint endpoint = usbInterface.getEndpoint(e);
                lines.add("  endpoint " + e
                        + " addr=0x" + hex2(endpoint.getAddress())
                        + " " + (endpoint.getDirection() == UsbConstants.USB_DIR_IN ? "IN" : "OUT")
                        + " " + endpointTypeName(endpoint.getType())
                        + " maxPacket=" + endpoint.getMaxPacketSize());
            }
        }

        return joinLines(lines);
    }

    private String friendlyDeviceName(UsbDevice device) {
        String product = safeUsbString(() -> device.getProductName());
        if (!TextUtils.isEmpty(product)) {
            return product;
        }
        String manufacturer = safeUsbString(() -> device.getManufacturerName());
        if (!TextUtils.isEmpty(manufacturer)) {
            return manufacturer + " USB device";
        }
        return "USB device " + device.getDeviceId();
    }

    private void logBytes(String prefix, byte[] buffer, int count) {
        byte[] copy = new byte[count];
        System.arraycopy(buffer, 0, copy, 0, count);
        s4Protocol.accept(copy, count);
        if (diagnosticsOpen) {
            // Forty of these a second. Written out behind a closed drawer they took UI time from every
            // frame of every game, and pushed the lines worth keeping out of the log in 8 s (3.37).
            log(prefix + " " + count + " byte(s)"
                    + " | hex " + toHex(copy)
                    + " | ascii " + toPrintableAscii(copy));
        }
        long now = System.currentTimeMillis();
        if (now - lastRawUploadMs >= 250) {
            lastRawUploadMs = now;
            publishRawBytes(prefix, copy);
        }
    }

    private void log(String message) {
        String timestamp = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date());
        synchronized (logText) {
            logText.append(timestamp).append("  ").append(message).append('\n');
            if (logText.length() > LOG_CHARS * 2) {
                logText.delete(0, logText.length() - LOG_CHARS);
            }
            if (!diagnosticsOpen || logShowPending) {
                return;
            }
            logShowPending = true;
        }
        uiTicker.postDelayed(this::showLog, 200);
    }

    /** The log as text; the drawer's view is filled from it only while the drawer is open. */
    private static final int LOG_CHARS = 24000;
    private final StringBuilder logText = new StringBuilder();
    private boolean logShowPending;

    private void showLog() {
        String text;
        synchronized (logText) {
            logShowPending = false;
            text = logText.substring(Math.max(0, logText.length() - LOG_CHARS));
        }
        if (logView != null) {
            logView.setText(text);
        }
    }

    private void setUploadStatus(String message) {
        runOnUiThread(() -> uploadStatusView.setText(message));
    }

    private static String serverUrlFromIntent(Intent intent) {
        if (intent == null) {
            return "";
        }
        Uri data = intent.getData();
        if (data == null) {
            return "";
        }
        String server = data.getQueryParameter("server");
        return server == null ? "" : server;
    }

    private static String normalizedServerUrl(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (!TextUtils.isEmpty(trimmed)
                && !trimmed.startsWith("http://")
                && !trimmed.startsWith("https://")) {
            trimmed = "http://" + trimmed;
        }
        return trimmed;
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            String normalized = normalizedServerUrl(value);
            if (!TextUtils.isEmpty(normalized)) {
                return normalized;
            }
        }
        return "";
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 3);
        for (byte value : bytes) {
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(hex2(value & 0xFF));
        }
        return builder.toString();
    }

    private static String toPrintableAscii(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length);
        for (byte value : bytes) {
            int b = value & 0xFF;
            if (b >= 32 && b <= 126) {
                builder.append((char) b);
            } else if (b == '\r') {
                builder.append("\\r");
            } else if (b == '\n') {
                builder.append("\\n");
            } else {
                builder.append('.');
            }
        }
        return builder.toString();
    }

    private Button button(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(getColorCompat(R.color.text_primary));
        return button;
    }

    private TextView addMetric(LinearLayout row, String label, String initialValue, boolean accent) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setPadding(dp(10), dp(9), dp(10), dp(9));
        cell.setBackgroundColor(getColorCompat(R.color.surface));

        TextView caption = new TextView(this);
        caption.setText(label);
        caption.setTextSize(9);
        caption.setLetterSpacing(0.1f);
        caption.setTypeface(Typeface.DEFAULT_BOLD);
        caption.setTextColor(getColorCompat(R.color.text_faint));
        cell.addView(caption);

        TextView value = new TextView(this);
        value.setText(initialValue);
        value.setTextSize(24);
        value.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        value.setTextColor(getColorCompat(accent ? R.color.primary : R.color.text_primary));
        cell.addView(value);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        params.rightMargin = dp(2);
        row.addView(cell, params);
        return value;
    }

    private static String formatElapsed(int totalSeconds) {
        int hours = totalSeconds / 3600;
        int minutes = (totalSeconds % 3600) / 60;
        int seconds = totalSeconds % 60;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    private static String formatPace(int secondsPer500m) {
        if (secondsPer500m <= 0 || secondsPer500m > 3599) {
            return "--:--";
        }
        return String.format(Locale.US, "%d:%02d", secondsPer500m / 60, secondsPer500m % 60);
    }

    private static String formatAge(long ageMs) {
        if (ageMs < 0) {
            return "none";
        }
        if (ageMs < 1000) {
            return ageMs + " ms";
        }
        return String.format(Locale.US, "%.1f s", ageMs / 1000f);
    }

    private TextView sectionHeader(String text) {
        TextView header = new TextView(this);
        header.setText(text);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setTextSize(16);
        header.setTextColor(getColorCompat(R.color.text_primary));
        header.setPadding(0, dp(14), 0, dp(6));
        return header;
    }

    private TextView bodyText(String text) {
        TextView body = new TextView(this);
        body.setText(text);
        body.setTextSize(13);
        body.setTextColor(getColorCompat(R.color.text_secondary));
        body.setTypeface(Typeface.MONOSPACE);
        return body;
    }

    private LinearLayout.LayoutParams weightParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        params.setMargins(dp(2), 0, dp(2), 0);
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int getColorCompat(int id) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return getColor(id);
        }
        return getResources().getColor(id);
    }

    private int pendingIntentFlags() {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return flags;
    }

    private static void safeClose(UsbSerialPort port) {
        try {
            port.close();
        } catch (IOException ignored) {
        }
    }

    private static String safeUsbString(UsbStringGetter getter) {
        try {
            return getter.get();
        } catch (SecurityException ignored) {
            return "";
        }
    }

    private static String fallback(String value) {
        return TextUtils.isEmpty(value) ? "n/a" : value;
    }

    private static String joinLines(List<String> lines) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                builder.append('\n');
            }
            builder.append(lines.get(i));
        }
        return builder.toString();
    }

    private static String usbClassName(int usbClass) {
        switch (usbClass) {
            case UsbConstants.USB_CLASS_APP_SPEC:
                return "app-specific";
            case UsbConstants.USB_CLASS_AUDIO:
                return "audio";
            case UsbConstants.USB_CLASS_CDC_DATA:
                return "cdc-data";
            case UsbConstants.USB_CLASS_COMM:
                return "communication";
            case UsbConstants.USB_CLASS_CONTENT_SEC:
                return "content-security";
            case UsbConstants.USB_CLASS_CSCID:
                return "smart-card";
            case UsbConstants.USB_CLASS_HID:
                return "hid";
            case UsbConstants.USB_CLASS_HUB:
                return "hub";
            case UsbConstants.USB_CLASS_MASS_STORAGE:
                return "mass-storage";
            case UsbConstants.USB_CLASS_MISC:
                return "misc";
            case UsbConstants.USB_CLASS_PER_INTERFACE:
                return "per-interface";
            case UsbConstants.USB_CLASS_PHYSICA:
                return "physical";
            case UsbConstants.USB_CLASS_PRINTER:
                return "printer";
            case UsbConstants.USB_CLASS_STILL_IMAGE:
                return "still-image";
            case UsbConstants.USB_CLASS_VENDOR_SPEC:
                return "vendor-specific";
            case UsbConstants.USB_CLASS_VIDEO:
                return "video";
            case UsbConstants.USB_CLASS_WIRELESS_CONTROLLER:
                return "wireless-controller";
            default:
                return "class-" + usbClass;
        }
    }

    private static String endpointTypeName(int type) {
        switch (type) {
            case UsbConstants.USB_ENDPOINT_XFER_BULK:
                return "bulk";
            case UsbConstants.USB_ENDPOINT_XFER_CONTROL:
                return "control";
            case UsbConstants.USB_ENDPOINT_XFER_INT:
                return "interrupt";
            case UsbConstants.USB_ENDPOINT_XFER_ISOC:
                return "isochronous";
            default:
                return "type-" + type;
        }
    }

    private static String hex4(int value) {
        return String.format(Locale.US, "%04X", value & 0xFFFF);
    }

    private static String hex2(int value) {
        return String.format(Locale.US, "%02X", value & 0xFF);
    }

    private interface UsbStringGetter {
        String get();
    }
}
