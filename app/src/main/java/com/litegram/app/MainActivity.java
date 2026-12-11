package com.litegram.app;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int LOGIN_REQ = 1001;
    private static final int CHECKPOINT_REQ = 1002;
    private static final int TAB_HOME = 0;
    private static final int TAB_REELS = 1;
    private static final int TAB_EXPLORE = 2;

    private final ExecutorService io = Executors.newFixedThreadPool(3);
    private final Handler main = new Handler(Looper.getMainLooper());
    private ImageLoader images;

    private int screenW;
    private float density;
    private int currentTab = TAB_HOME;

    // Root containers
    private FrameLayout contentHost;
    private FrameLayout modalOverlay;
    private NativeVideoView modalVideo;
    private View navDivider;
    private LinearLayout navBar;
    private FrameLayout exitFsPill;
    private boolean isFullscreen;
    private ImageView[] navIcons = new ImageView[4];

    // Home tab
    private LinearLayout homeView;
    private LinearLayout homeTopBar;
    private LinearLayout storiesRow;
    private ListView homeList;
    private ProgressBar homeLoader;
    private final List<MediaItem> homeItems = new ArrayList<>();
    private HomeAdapter homeAdapter;
    private String homeCursor;
    private boolean homeLoading;
    private NativeVideoView activeHomeVideo;

    // Reels tab
    private FrameLayout reelsView;
    private FrameLayout reelsCard;
    private ImageView reelsAdjacentPoster;
    private int adjacentBoundIndex = -1;
    private NativeVideoView reelsPlayer;
    private ImageView reelsAvatar;
    private TextView reelsUser;
    private TextView reelsCaption;
    private ImageView reelsLikeIcon;
    private TextView reelsLikeCount;
    private ImageView reelsMuteIcon;
    private ImageView reelsFsIcon;
    private ProgressBar reelsLoader;
    private final List<MediaItem> reelItems = new ArrayList<>();
    private int reelIndex = 0;
    private String reelCursor;
    private boolean reelLoading;
    private boolean reelAnimating;
    private float dragStartY;
    private float dragLastDy;
    private boolean draggingReel;
    private VelocityTracker velocityTracker;

    // Explore tab
    private FrameLayout exploreView;
    private GridView exploreGrid;
    private ProgressBar exploreLoader;
    private final List<MediaItem> exploreItems = new ArrayList<>();
    private ExploreAdapter exploreAdapter;
    private String exploreCursor;
    private boolean exploreLoading;

    private boolean checkpointOpen;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        enableHighRefreshRate();
        IgApi.init(this);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        screenW = dm.widthPixels;
        density = dm.density;
        images = new ImageLoader(this);

        buildRootLayout();

        if (!IgApi.isLoggedIn()) {
            Intent i = new Intent(this, WebActivity.class);
            i.putExtra(WebActivity.EXTRA_LOGIN_MODE, true);
            startActivityForResult(i, LOGIN_REQ);
        } else {
            loadInitialData();
        }
    }

    private int dp(int v) {
        return Math.round(v * density);
    }

    private void buildRootLayout() {
        FrameLayout outer = new FrameLayout(this);
        outer.setBackgroundColor(Color.BLACK);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);

        contentHost = new FrameLayout(this);
        root.addView(contentHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Divider
        navDivider = new View(this);
        navDivider.setBackgroundColor(0xFF1F1F1F);
        root.addView(navDivider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        // Bottom icon navigation bar
        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackgroundColor(Color.BLACK);
        int[] iconRes = {
                R.drawable.ic_nav_home,
                R.drawable.ic_nav_reels,
                R.drawable.ic_nav_explore,
                R.drawable.ic_nav_dm
        };
        for (int i = 0; i < iconRes.length; i++) {
            final int idx = i;
            FrameLayout slot = new FrameLayout(this);
            slot.setPadding(0, dp(12), 0, dp(12));
            slot.setOnClickListener(v -> onNavClick(idx));

            ImageView iv = new ImageView(this);
            iv.setImageResource(iconRes[i]);
            iv.setColorFilter(i == 0 ? Color.WHITE : 0xFF777777);
            slot.addView(iv, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
            navIcons[i] = iv;

            navBar.addView(slot, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(navBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        outer.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Floating Exit-Fullscreen pill (shown only when fullscreen on Home/Explore)
        exitFsPill = new FrameLayout(this);
        GradientDrawable exitBg = new GradientDrawable();
        exitBg.setShape(GradientDrawable.OVAL);
        exitBg.setColor(0x77000000);
        exitFsPill.setBackground(exitBg);
        exitFsPill.setVisibility(View.GONE);
        exitFsPill.setOnClickListener(v -> setFullscreen(false));
        ImageView exitIv = new ImageView(this);
        exitIv.setImageResource(R.drawable.ic_fullscreen_exit);
        exitFsPill.addView(exitIv, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        FrameLayout.LayoutParams efp = new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.TOP | Gravity.END);
        efp.setMargins(0, dp(14), dp(14), 0);
        outer.addView(exitFsPill, efp);

        // Fullscreen modal overlay (for Explore tap-to-view)
        modalOverlay = new FrameLayout(this);
        modalOverlay.setBackgroundColor(Color.BLACK);
        modalOverlay.setVisibility(View.GONE);
        outer.addView(modalOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(outer);

        buildHomeTab();
        buildReelsTab();
        buildExploreTab();
        showTab(TAB_HOME);
    }

    private void buildHomeTab() {
        homeView = new LinearLayout(this);
        homeView.setOrientation(LinearLayout.VERTICAL);
        homeView.setBackgroundColor(Color.BLACK);

        // Minimal top header
        homeTopBar = new LinearLayout(this);
        homeTopBar.setOrientation(LinearLayout.HORIZONTAL);
        homeTopBar.setGravity(Gravity.CENTER_VERTICAL);
        homeTopBar.setPadding(dp(16), dp(12), dp(16), dp(10));

        TextView title = new TextView(this);
        title.setText("Litegram");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        title.setTypeface(null, Typeface.BOLD);
        homeTopBar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView homeFsBtn = new ImageView(this);
        homeFsBtn.setImageResource(R.drawable.ic_fullscreen);
        homeFsBtn.setColorFilter(0xFFAAAAAA);
        homeFsBtn.setPadding(dp(8), dp(6), dp(12), dp(6));
        homeFsBtn.setOnClickListener(v -> setFullscreen(!isFullscreen));
        homeTopBar.addView(homeFsBtn, new LinearLayout.LayoutParams(dp(40), dp(34)));

        TextView refresh = new TextView(this);
        refresh.setText("Refresh");
        refresh.setTextColor(0xFFAAAAAA);
        refresh.setTextSize(13);
        refresh.setPadding(dp(6), dp(6), dp(4), dp(6));
        refresh.setOnClickListener(v -> refreshHome());
        homeTopBar.addView(refresh);
        homeView.addView(homeTopBar);

        FrameLayout listWrap = new FrameLayout(this);
        homeList = new ListView(this);
        homeList.setBackgroundColor(Color.BLACK);
        homeList.setDivider(null);
        homeList.setDividerHeight(0);
        homeList.setVerticalScrollBarEnabled(false);

        // Stories strip as ListView header
        HorizontalScrollView storiesScroll = new HorizontalScrollView(this);
        storiesScroll.setHorizontalScrollBarEnabled(false);
        storiesRow = new LinearLayout(this);
        storiesRow.setOrientation(LinearLayout.HORIZONTAL);
        storiesRow.setPadding(dp(10), dp(6), dp(10), dp(10));
        storiesScroll.addView(storiesRow);
        homeList.addHeaderView(storiesScroll, null, false);

        homeAdapter = new HomeAdapter();
        homeList.setAdapter(homeAdapter);
        homeList.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {
                if (scrollState == SCROLL_STATE_IDLE) {
                    autoPlayVisibleHomeVideo();
                }
            }

            @Override
            public void onScroll(AbsListView view, int firstVisible, int visibleCount, int totalCount) {
                if (!homeLoading && homeCursor != null && totalCount >= 2
                        && firstVisible + visibleCount >= totalCount - 3) {
                    loadMoreHome();
                }
            }
        });

        listWrap.addView(homeList, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        homeLoader = new ProgressBar(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER);
        listWrap.addView(homeLoader, lp);

        homeView.addView(listWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        contentHost.addView(homeView);
    }

    private void buildReelsTab() {
        reelsView = new FrameLayout(this);
        reelsView.setBackgroundColor(Color.BLACK);
        reelsView.setClipChildren(true);

        reelsAdjacentPoster = new ImageView(this);
        reelsAdjacentPoster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        reelsAdjacentPoster.setBackgroundColor(Color.BLACK);
        reelsAdjacentPoster.setVisibility(View.INVISIBLE);
        reelsView.addView(reelsAdjacentPoster, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        reelsCard = new FrameLayout(this);
        reelsCard.setBackgroundColor(Color.BLACK);

        reelsPlayer = new NativeVideoView(this);
        reelsPlayer.setCenterCrop(true);
        reelsCard.addView(reelsPlayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Finger-tracking vertical drag with smooth slide/snap animation + tap pause + double-tap like
        GestureDetector tapDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                reelsPlayer.togglePlayPause();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                likeCurrentReel();
                return true;
            }
        });

        reelsPlayer.setOnTouchListener((v, ev) -> {
            if (reelAnimating) return true;
            tapDetector.onTouchEvent(ev);
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragStartY = ev.getRawY();
                    dragLastDy = 0f;
                    draggingReel = false;
                    if (velocityTracker != null) velocityTracker.recycle();
                    velocityTracker = VelocityTracker.obtain();
                    velocityTracker.addMovement(ev);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (velocityTracker != null) velocityTracker.addMovement(ev);
                    float dy = ev.getRawY() - dragStartY;
                    if (!draggingReel && Math.abs(dy) > dp(12)) {
                        draggingReel = true;
                    }
                    if (draggingReel) {
                        int h = Math.max(1, reelsView.getHeight());
                        boolean atStart = (reelIndex == 0 && dy > 0);
                        boolean atEnd = (reelIndex >= reelItems.size() - 1 && dy < 0);
                        float damped = (atStart || atEnd) ? dy * 0.25f : dy;
                        dragLastDy = damped;
                        reelsCard.setTranslationY(damped);

                        int adjIdx = damped < 0 ? reelIndex + 1 : reelIndex - 1;
                        if (!atStart && !atEnd && adjIdx >= 0 && adjIdx < reelItems.size()) {
                            if (adjacentBoundIndex != adjIdx) {
                                adjacentBoundIndex = adjIdx;
                                images.load(reelItems.get(adjIdx).imageUrl, reelsAdjacentPoster, screenW);
                            }
                            reelsAdjacentPoster.setVisibility(View.VISIBLE);
                            reelsAdjacentPoster.setTranslationY((damped < 0 ? h : -h) + damped);
                        } else {
                            reelsAdjacentPoster.setVisibility(View.INVISIBLE);
                        }
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    float vy = 0f;
                    if (velocityTracker != null) {
                        velocityTracker.computeCurrentVelocity(1000);
                        vy = velocityTracker.getYVelocity();
                        velocityTracker.recycle();
                        velocityTracker = null;
                    }
                    if (draggingReel) {
                        draggingReel = false;
                        int h = Math.max(1, reelsView.getHeight());
                        float rawDy = ev.getRawY() - dragStartY;
                        boolean fastUp = vy < -1200f && rawDy < -dp(48);
                        boolean fastDown = vy > 1200f && rawDy > dp(48);
                        boolean farUp = rawDy < -h * 0.22f;
                        boolean farDown = rawDy > h * 0.22f;

                        if ((farUp || fastUp) && reelIndex + 1 < reelItems.size()) {
                            animateReelSwitch(1);
                        } else if ((farDown || fastDown) && reelIndex > 0) {
                            animateReelSwitch(-1);
                        } else {
                            reelsCard.animate().translationY(0f).setDuration(170)
                                    .setInterpolator(new DecelerateInterpolator()).start();
                            if (reelsAdjacentPoster.getVisibility() == View.VISIBLE) {
                                float resetY = dragLastDy < 0 ? h : -h;
                                reelsAdjacentPoster.animate().translationY(resetY).setDuration(170)
                                        .setInterpolator(new DecelerateInterpolator())
                                        .withEndAction(() -> reelsAdjacentPoster.setVisibility(View.INVISIBLE))
                                        .start();
                            }
                        }
                    }
                    break;
            }
            return true;
        });

        // Bottom info overlay (avatar + @username + caption, no dark hue)
        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setPadding(dp(16), dp(24), dp(76), dp(18));

        LinearLayout userRow = new LinearLayout(this);
        userRow.setOrientation(LinearLayout.HORIZONTAL);
        userRow.setGravity(Gravity.CENTER_VERTICAL);

        reelsAvatar = new ImageView(this);
        reelsAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        reelsAvatar.setClipToOutline(true);
        GradientDrawable avCircle = new GradientDrawable();
        avCircle.setShape(GradientDrawable.OVAL);
        avCircle.setColor(0xFF222222);
        reelsAvatar.setBackground(avCircle);
        userRow.addView(reelsAvatar, new LinearLayout.LayoutParams(dp(32), dp(32)));

        reelsUser = new TextView(this);
        reelsUser.setTextColor(Color.WHITE);
        reelsUser.setTextSize(15);
        reelsUser.setTypeface(null, Typeface.BOLD);
        reelsUser.setPadding(dp(10), 0, 0, 0);
        reelsUser.setShadowLayer(4f, 0f, 1f, 0xAA000000);
        userRow.addView(reelsUser);
        overlay.addView(userRow);

        reelsCaption = new TextView(this);
        reelsCaption.setTextColor(0xFFEEEEEE);
        reelsCaption.setTextSize(13);
        reelsCaption.setMaxLines(2);
        reelsCaption.setEllipsize(TextUtils.TruncateAt.END);
        reelsCaption.setPadding(0, dp(8), 0, 0);
        reelsCaption.setShadowLayer(4f, 0f, 1f, 0xAA000000);
        overlay.addView(reelsCaption);

        reelsCard.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        // Right-side icon action rail (Heart + Count, Mute pill)
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        actions.setGravity(Gravity.CENTER_HORIZONTAL);
        actions.setPadding(dp(8), dp(8), dp(14), dp(22));

        LinearLayout likeCol = new LinearLayout(this);
        likeCol.setOrientation(LinearLayout.VERTICAL);
        likeCol.setGravity(Gravity.CENTER_HORIZONTAL);
        likeCol.setPadding(dp(8), dp(8), dp(8), dp(14));
        likeCol.setOnClickListener(v -> likeCurrentReel());

        reelsLikeIcon = new ImageView(this);
        reelsLikeIcon.setImageResource(R.drawable.ic_heart);
        likeCol.addView(reelsLikeIcon, new LinearLayout.LayoutParams(dp(28), dp(28)));

        reelsLikeCount = new TextView(this);
        reelsLikeCount.setTextColor(Color.WHITE);
        reelsLikeCount.setTextSize(12);
        reelsLikeCount.setSingleLine(true);
        reelsLikeCount.setPadding(0, dp(4), 0, 0);
        reelsLikeCount.setShadowLayer(4f, 0f, 1f, 0xCC000000);
        likeCol.addView(reelsLikeCount);
        actions.addView(likeCol);

        FrameLayout dlPill = new FrameLayout(this);
        GradientDrawable dlBg = new GradientDrawable();
        dlBg.setShape(GradientDrawable.OVAL);
        dlBg.setColor(0x66000000);
        dlPill.setBackground(dlBg);
        dlPill.setOnClickListener(v -> {
            if (reelIndex >= 0 && reelIndex < reelItems.size()) {
                downloadVideo(reelItems.get(reelIndex));
            }
        });
        ImageView dlIcon = new ImageView(this);
        dlIcon.setImageResource(R.drawable.ic_download);
        dlPill.addView(dlIcon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        dlLp.bottomMargin = dp(12);
        actions.addView(dlPill, dlLp);

        FrameLayout mutePill = new FrameLayout(this);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setShape(GradientDrawable.OVAL);
        pillBg.setColor(0x66000000);
        mutePill.setBackground(pillBg);
        mutePill.setOnClickListener(v -> {
            boolean m = reelsPlayer.toggleMute();
            reelsMuteIcon.setImageResource(m ? R.drawable.ic_volume_off : R.drawable.ic_volume_on);
        });
        reelsMuteIcon = new ImageView(this);
        reelsMuteIcon.setImageResource(R.drawable.ic_volume_on);
        mutePill.addView(reelsMuteIcon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        LinearLayout.LayoutParams mpLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        mpLp.bottomMargin = dp(12);
        actions.addView(mutePill, mpLp);

        FrameLayout fsPill = new FrameLayout(this);
        GradientDrawable fsBg = new GradientDrawable();
        fsBg.setShape(GradientDrawable.OVAL);
        fsBg.setColor(0x66000000);
        fsPill.setBackground(fsBg);
        fsPill.setOnClickListener(v -> setFullscreen(!isFullscreen));
        reelsFsIcon = new ImageView(this);
        reelsFsIcon.setImageResource(R.drawable.ic_fullscreen);
        fsPill.addView(reelsFsIcon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        actions.addView(fsPill, new LinearLayout.LayoutParams(dp(40), dp(40)));

        reelsCard.addView(actions, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END));

        reelsView.addView(reelsCard, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        reelsLoader = new ProgressBar(this);
        reelsView.addView(reelsLoader, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));

        contentHost.addView(reelsView);
    }

    private void animateReelSwitch(final int delta) {
        int h = Math.max(1, reelsView.getHeight());
        int targetIdx = reelIndex + delta;
        if (targetIdx < 0 || targetIdx >= reelItems.size()) return;
        reelAnimating = true;

        if (adjacentBoundIndex != targetIdx) {
            adjacentBoundIndex = targetIdx;
            images.load(reelItems.get(targetIdx).imageUrl, reelsAdjacentPoster, screenW);
        }
        reelsAdjacentPoster.setVisibility(View.VISIBLE);
        if (reelsAdjacentPoster.getTranslationY() == 0f) {
            reelsAdjacentPoster.setTranslationY(delta > 0 ? h : -h);
        }

        float exitY = delta > 0 ? -h : h;
        DecelerateInterpolator interp = new DecelerateInterpolator();
        reelsAdjacentPoster.animate()
                .translationY(0f)
                .setDuration(200)
                .setInterpolator(interp)
                .start();
        reelsCard.animate()
                .translationY(exitY)
                .setDuration(200)
                .setInterpolator(interp)
                .withEndAction(() -> {
                    reelIndex = targetIdx;
                    reelsCard.setTranslationY(0f);
                    playCurrentReel();
                    reelsAdjacentPoster.setVisibility(View.INVISIBLE);
                    adjacentBoundIndex = -1;
                    reelAnimating = false;
                })
                .start();
    }

    private void buildExploreTab() {
        exploreView = new FrameLayout(this);
        exploreView.setBackgroundColor(Color.BLACK);

        exploreGrid = new GridView(this);
        exploreGrid.setNumColumns(3);
        exploreGrid.setHorizontalSpacing(dp(2));
        exploreGrid.setVerticalSpacing(dp(2));
        exploreGrid.setBackgroundColor(Color.BLACK);
        exploreGrid.setVerticalScrollBarEnabled(false);

        exploreAdapter = new ExploreAdapter();
        exploreGrid.setAdapter(exploreAdapter);
        exploreGrid.setOnItemClickListener((parent, view, pos, id) -> {
            if (pos >= 0 && pos < exploreItems.size()) {
                openModalMedia(exploreItems.get(pos));
            }
        });
        exploreGrid.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {}

            @Override
            public void onScroll(AbsListView view, int first, int visible, int total) {
                if (!exploreLoading && exploreCursor != null && total > 6 && first + visible >= total - 6) {
                    loadMoreExplore();
                }
            }
        });

        exploreView.addView(exploreGrid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        exploreLoader = new ProgressBar(this);
        exploreView.addView(exploreLoader, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));

        contentHost.addView(exploreView);
    }

    private void onNavClick(int idx) {
        if (idx == 3) {
            pauseAllVideo();
            Intent i = new Intent(this, WebActivity.class);
            i.putExtra(WebActivity.EXTRA_URL, "https://www.instagram.com/direct/inbox/");
            startActivity(i);
            return;
        }
        showTab(idx);
    }

    private void showTab(int tab) {
        currentTab = tab;
        homeView.setVisibility(tab == TAB_HOME ? View.VISIBLE : View.GONE);
        reelsView.setVisibility(tab == TAB_REELS ? View.VISIBLE : View.GONE);
        exploreView.setVisibility(tab == TAB_EXPLORE ? View.VISIBLE : View.GONE);

        for (int i = 0; i < 3; i++) {
            navIcons[i].setColorFilter(i == tab ? Color.WHITE : 0xFF777777);
        }

        if (tab == TAB_REELS) {
            pauseHomeVideo();
            if (reelItems.isEmpty()) {
                loadMoreReels();
            } else {
                playCurrentReel();
            }
        } else {
            reelsPlayer.pause();
            if (tab == TAB_HOME) {
                main.post(this::autoPlayVisibleHomeVideo);
            } else if (tab == TAB_EXPLORE) {
                pauseHomeVideo();
                if (exploreItems.isEmpty()) loadMoreExplore();
            }
        }
    }

    private void loadInitialData() {
        refreshHome();
        // Preload Reels list metadata in background so switching to Reels is instant
        if (reelItems.isEmpty()) loadMoreReels();
    }

    private void refreshHome() {
        homeCursor = null;
        homeLoading = true;
        homeLoader.setVisibility(View.VISIBLE);
        io.execute(() -> {
            List<IgApi.StoryUser> stories = IgApi.fetchStories();
            IgApi.PageResult page = IgApi.fetchHomeFeed(null);
            main.post(() -> {
                homeLoading = false;
                homeLoader.setVisibility(View.GONE);
                if (checkPendingCheckpoint()) return;
                renderStories(stories);
                homeItems.clear();
                homeItems.addAll(page.items);
                homeCursor = page.nextCursor;
                homeAdapter.notifyDataSetChanged();
                if (currentTab == TAB_HOME) {
                    main.postDelayed(this::autoPlayVisibleHomeVideo, 150);
                }
            });
        });
    }

    private void loadMoreHome() {
        if (homeLoading || homeCursor == null) return;
        homeLoading = true;
        final String cur = homeCursor;
        io.execute(() -> {
            IgApi.PageResult page = IgApi.fetchHomeFeed(cur);
            main.post(() -> {
                homeLoading = false;
                homeCursor = page.nextCursor;
                if (!page.items.isEmpty()) {
                    homeItems.addAll(page.items);
                    homeAdapter.notifyDataSetChanged();
                }
            });
        });
    }

    private void renderStories(List<IgApi.StoryUser> stories) {
        storiesRow.removeAllViews();
        int avatarPx = dp(58);
        for (IgApi.StoryUser su : stories) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setPadding(dp(6), 0, dp(6), 0);

            FrameLayout ring = new FrameLayout(this);
            GradientDrawable ringBg = new GradientDrawable();
            ringBg.setShape(GradientDrawable.OVAL);
            ringBg.setStroke(dp(2), su.seen ? 0xFF444444 : 0xFFE1306C);
            ring.setBackground(ringBg);
            ring.setPadding(dp(3), dp(3), dp(3), dp(3));

            ImageView av = new ImageView(this);
            av.setScaleType(ImageView.ScaleType.CENTER_CROP);
            av.setClipToOutline(true);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(0xFF222222);
            av.setBackground(circle);
            images.load(su.avatarUrl, av, avatarPx);
            ring.addView(av, new FrameLayout.LayoutParams(avatarPx, avatarPx));
            col.addView(ring);

            TextView name = new TextView(this);
            name.setText(su.username);
            name.setTextColor(0xFFCCCCCC);
            name.setTextSize(11);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setGravity(Gravity.CENTER);
            name.setPadding(0, dp(4), 0, 0);
            col.addView(name, new LinearLayout.LayoutParams(dp(68), ViewGroup.LayoutParams.WRAP_CONTENT));

            storiesRow.addView(col);
        }
    }

    private void loadMoreReels() {
        if (reelLoading) return;
        reelLoading = true;
        if (reelItems.isEmpty()) reelsLoader.setVisibility(View.VISIBLE);
        final String cur = reelCursor;
        io.execute(() -> {
            IgApi.PageResult page = IgApi.fetchReels(cur);
            main.post(() -> {
                reelLoading = false;
                reelsLoader.setVisibility(View.GONE);
                reelCursor = page.nextCursor;
                boolean wasEmpty = reelItems.isEmpty();
                java.util.HashSet<String> existing = new java.util.HashSet<>();
                for (MediaItem m : reelItems) existing.add(m.pk);
                for (MediaItem m : page.items) {
                    if (existing.add(m.pk)) reelItems.add(m);
                }
                if (wasEmpty && !reelItems.isEmpty()) {
                    if (currentTab == TAB_REELS) {
                        reelIndex = 0;
                        playCurrentReel();
                    } else {
                        // Pre-buffer first reel start in background while user is on Home
                        MediaItem first = reelItems.get(0);
                        reelsPlayer.preloadNext(first.videoUrl);
                        images.preload(first.imageUrl, screenW);
                        images.preload(first.userAvatar, dp(32));
                    }
                }
            });
        });
    }

    private void playCurrentReel() {
        if (reelItems.isEmpty() || reelIndex < 0 || reelIndex >= reelItems.size()) return;
        MediaItem item = reelItems.get(reelIndex);
        IgApi.markWatched(item.pk);
        reelsUser.setText(item.username);
        reelsCaption.setText(item.caption);
        images.load(item.userAvatar, reelsAvatar, dp(32));
        updateReelLikeLabel(item);
        images.load(item.imageUrl, reelsPlayer.getPosterView(), screenW);
        reelsPlayer.play(item.videoUrl, reelsPlayer.isMuted());
        reelsMuteIcon.setImageResource(reelsPlayer.isMuted() ? R.drawable.ic_volume_off : R.drawable.ic_volume_on);

        // Preload next reel video start + next 3 posters/avatars
        if (reelIndex + 1 < reelItems.size()) {
            reelsPlayer.preloadNext(reelItems.get(reelIndex + 1).videoUrl);
        }
        for (int k = 1; k <= 3; k++) {
            int ni = reelIndex + k;
            if (ni < reelItems.size()) {
                MediaItem next = reelItems.get(ni);
                images.preload(next.imageUrl, screenW);
                images.preload(next.userAvatar, dp(32));
            }
        }

        if (reelIndex >= reelItems.size() - 3 && reelCursor != null) {
            loadMoreReels();
        }
    }

    private void likeCurrentReel() {
        if (reelIndex < 0 || reelIndex >= reelItems.size()) return;
        MediaItem item = reelItems.get(reelIndex);
        boolean next = !item.hasLiked;
        item.hasLiked = next;
        item.likeCount += next ? 1 : -1;
        updateReelLikeLabel(item);
        io.execute(() -> IgApi.toggleLike(item.pk, next));
    }

    private void updateReelLikeLabel(MediaItem item) {
        reelsLikeIcon.setImageResource(item.hasLiked ? R.drawable.ic_heart_filled : R.drawable.ic_heart);
        reelsLikeCount.setText(item.hideLikeCount ? "" : formatCount(item.likeCount));
    }

    private void loadMoreExplore() {
        if (exploreLoading) return;
        exploreLoading = true;
        if (exploreItems.isEmpty()) exploreLoader.setVisibility(View.VISIBLE);
        final String cur = exploreCursor;
        io.execute(() -> {
            IgApi.PageResult page = IgApi.fetchExplore(cur);
            main.post(() -> {
                exploreLoading = false;
                exploreLoader.setVisibility(View.GONE);
                exploreCursor = page.nextCursor;
                exploreItems.addAll(page.items);
                exploreAdapter.notifyDataSetChanged();
            });
        });
    }

    private void openModalMedia(MediaItem item) {
        pauseAllVideo();
        modalOverlay.removeAllViews();

        if (item.isVideo) {
            modalVideo = new NativeVideoView(this);
            modalVideo.setCenterCrop(false);
            images.load(item.imageUrl, modalVideo.getPosterView(), screenW);
            modalVideo.play(item.videoUrl, false);
            modalVideo.setOnClickListener(v -> modalVideo.togglePlayPause());
            modalOverlay.addView(modalVideo, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } else {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            images.load(item.imageUrl, iv, screenW);
            modalOverlay.addView(iv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        LinearLayout topBtns = new LinearLayout(this);
        topBtns.setOrientation(LinearLayout.HORIZONTAL);
        topBtns.setGravity(Gravity.CENTER_VERTICAL);
        if (item.isVideo) {
            FrameLayout dlBtn = new FrameLayout(this);
            GradientDrawable dlBg = new GradientDrawable();
            dlBg.setShape(GradientDrawable.OVAL);
            dlBg.setColor(0x88000000);
            dlBtn.setBackground(dlBg);
            dlBtn.setOnClickListener(v -> downloadVideo(item));
            ImageView dlIv = new ImageView(this);
            dlIv.setImageResource(R.drawable.ic_download);
            dlBtn.addView(dlIv, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(38), dp(38));
            dlp.rightMargin = dp(10);
            topBtns.addView(dlBtn, dlp);
        }

        TextView close = new TextView(this);
        close.setText("Close");
        close.setTextColor(Color.WHITE);
        close.setBackgroundColor(0x88000000);
        close.setPadding(dp(14), dp(8), dp(14), dp(8));
        close.setOnClickListener(v -> closeModal());
        topBtns.addView(close);

        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        clp.setMargins(0, dp(16), dp(16), 0);
        modalOverlay.addView(topBtns, clp);

        modalOverlay.setVisibility(View.VISIBLE);
    }

    private void closeModal() {
        if (modalVideo != null) {
            modalVideo.release();
            modalVideo = null;
        }
        modalOverlay.removeAllViews();
        modalOverlay.setVisibility(View.GONE);
    }

    private void autoPlayVisibleHomeVideo() {
        if (currentTab != TAB_HOME || homeList == null) return;
        NativeVideoView best = null;
        String bestUrl = null;
        int bestDist = Integer.MAX_VALUE;
        int midY = homeList.getHeight() / 2;

        for (int i = 0; i < homeList.getChildCount(); i++) {
            View child = homeList.getChildAt(i);
            Object tag = child.getTag();
            if (!(tag instanceof HomeHolder)) continue;
            HomeHolder h = (HomeHolder) tag;
            if (h.boundItem == null || !h.boundItem.isVideo) continue;
            int center = (child.getTop() + child.getBottom()) / 2;
            int dist = Math.abs(center - midY);
            if (dist < bestDist && child.getBottom() > dp(80) && child.getTop() < homeList.getHeight() - dp(80)) {
                bestDist = dist;
                best = h.video;
                bestUrl = h.boundItem.videoUrl;
            }
        }

        if (activeHomeVideo != null && activeHomeVideo != best) {
            activeHomeVideo.pause();
        }
        activeHomeVideo = best;
        if (best != null && bestUrl != null) {
            best.play(bestUrl, best.isMuted());
            // Mark watched & preload next video upload in Home feed
            for (int i = 0; i < homeItems.size(); i++) {
                if (bestUrl.equals(homeItems.get(i).videoUrl)) {
                    IgApi.markWatched(homeItems.get(i).pk);
                    for (int j = i + 1; j < homeItems.size(); j++) {
                        if (homeItems.get(j).isVideo) {
                            best.preloadNext(homeItems.get(j).videoUrl);
                            break;
                        }
                    }
                    break;
                }
            }
        }
    }

    private void pauseHomeVideo() {
        if (activeHomeVideo != null) {
            activeHomeVideo.pause();
        }
    }

    private void pauseAllVideo() {
        pauseHomeVideo();
        if (reelsPlayer != null) reelsPlayer.pause();
        if (modalVideo != null) modalVideo.pause();
    }

    private void downloadVideo(MediaItem item) {
        if (item == null || item.videoUrl == null || item.videoUrl.isEmpty()) return;
        try {
            String safeUser = (item.username != null && !item.username.isEmpty())
                    ? item.username.replaceAll("[^a-zA-Z0-9._-]", "") : "video";
            String fileName = "Litegram_" + safeUser + "_" + item.pk + ".mp4";
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(item.videoUrl));
            req.addRequestHeader("User-Agent", IgApi.USER_AGENT);
            req.setTitle(fileName);
            req.setMimeType("video/mp4");
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm != null) {
                dm.enqueue(req);
                Toast.makeText(this, "Downloading to Downloads...", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Download failed", Toast.LENGTH_SHORT).show();
        }
    }

    private static String formatCount(int n) {
        if (n >= 1_000_000) return String.format("%.1fM", n / 1_000_000f);
        if (n >= 1_000) return String.format("%.1fK", n / 1_000f);
        return String.valueOf(Math.max(0, n));
    }

    private final class HomeHolder {
        ImageView avatar;
        TextView user;
        FrameLayout mediaBox;
        ImageView photo;
        NativeVideoView video;
        TextView likeBtn;
        ImageView downloadBtn;
        TextView caption;
        MediaItem boundItem;
    }

    private final class HomeAdapter extends BaseAdapter {
        @Override
        public int getCount() { return homeItems.size(); }

        @Override
        public MediaItem getItem(int pos) { return homeItems.get(pos); }

        @Override
        public long getItemId(int pos) { return pos; }

        @Override
        public View getView(int pos, View convertView, ViewGroup parent) {
            HomeHolder h;
            if (convertView == null) {
                LinearLayout card = new LinearLayout(MainActivity.this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setBackgroundColor(Color.BLACK);
                card.setPadding(0, 0, 0, dp(16));

                // Header
                LinearLayout hdr = new LinearLayout(MainActivity.this);
                hdr.setOrientation(LinearLayout.HORIZONTAL);
                hdr.setGravity(Gravity.CENTER_VERTICAL);
                hdr.setPadding(dp(12), dp(8), dp(12), dp(8));

                h = new HomeHolder();
                h.avatar = new ImageView(MainActivity.this);
                h.avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
                h.avatar.setClipToOutline(true);
                GradientDrawable avBg = new GradientDrawable();
                avBg.setShape(GradientDrawable.OVAL);
                avBg.setColor(0xFF222222);
                h.avatar.setBackground(avBg);
                hdr.addView(h.avatar, new LinearLayout.LayoutParams(dp(32), dp(32)));

                h.user = new TextView(MainActivity.this);
                h.user.setTextColor(Color.WHITE);
                h.user.setTextSize(14);
                h.user.setTypeface(null, Typeface.BOLD);
                h.user.setPadding(dp(10), 0, 0, 0);
                hdr.addView(h.user);
                card.addView(hdr);

                // Media container
                h.mediaBox = new FrameLayout(MainActivity.this);
                h.mediaBox.setBackgroundColor(0xFF111111);

                h.photo = new ImageView(MainActivity.this);
                h.photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
                h.mediaBox.addView(h.photo, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                h.video = new NativeVideoView(MainActivity.this);
                h.video.setCenterCrop(true);
                h.video.setMuted(true);
                h.video.setOnClickListener(v -> h.video.toggleMute());
                h.mediaBox.addView(h.video, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                card.addView(h.mediaBox, new LinearLayout.LayoutParams(screenW, screenW));

                // Actions row (Like + Download for videos)
                LinearLayout actRow = new LinearLayout(MainActivity.this);
                actRow.setOrientation(LinearLayout.HORIZONTAL);
                actRow.setGravity(Gravity.CENTER_VERTICAL);
                actRow.setPadding(dp(12), dp(8), dp(12), dp(4));

                h.likeBtn = new TextView(MainActivity.this);
                h.likeBtn.setTextSize(14);
                h.likeBtn.setOnClickListener(v -> {
                    if (h.boundItem == null) return;
                    boolean next = !h.boundItem.hasLiked;
                    h.boundItem.hasLiked = next;
                    h.boundItem.likeCount += next ? 1 : -1;
                    bindLike(h.likeBtn, h.boundItem);
                    final String pk = h.boundItem.pk;
                    io.execute(() -> IgApi.toggleLike(pk, next));
                });
                actRow.addView(h.likeBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                h.downloadBtn = new ImageView(MainActivity.this);
                h.downloadBtn.setImageResource(R.drawable.ic_download);
                h.downloadBtn.setPadding(dp(6), dp(4), dp(4), dp(4));
                h.downloadBtn.setOnClickListener(v -> {
                    if (h.boundItem != null && h.boundItem.isVideo) {
                        downloadVideo(h.boundItem);
                    }
                });
                actRow.addView(h.downloadBtn, new LinearLayout.LayoutParams(dp(32), dp(32)));
                card.addView(actRow);

                h.caption = new TextView(MainActivity.this);
                h.caption.setTextColor(0xFFDDDDDD);
                h.caption.setTextSize(13);
                h.caption.setMaxLines(3);
                h.caption.setEllipsize(TextUtils.TruncateAt.END);
                h.caption.setPadding(dp(12), 0, dp(12), 0);
                card.addView(h.caption);

                card.setTag(h);
                convertView = card;
            } else {
                h = (HomeHolder) convertView.getTag();
            }

            MediaItem item = homeItems.get(pos);
            h.boundItem = item;
            h.user.setText(item.username);
            images.load(item.userAvatar, h.avatar, dp(32));

            // Aspect ratio clamped between 1:1 and 4:5 (like native Instagram)
            int targetH = screenW;
            if (item.width > 0 && item.height > 0) {
                float ratio = (float) item.height / item.width;
                ratio = Math.max(0.6f, Math.min(1.25f, ratio));
                targetH = Math.round(screenW * ratio);
            }
            ViewGroup.LayoutParams mlp = h.mediaBox.getLayoutParams();
            if (mlp.height != targetH) {
                mlp.height = targetH;
                h.mediaBox.setLayoutParams(mlp);
            }

            if (item.isVideo) {
                h.photo.setVisibility(View.GONE);
                h.video.setVisibility(View.VISIBLE);
                if (activeHomeVideo != h.video) {
                    h.video.release();
                }
                images.load(item.imageUrl, h.video.getPosterView(), screenW);
            } else {
                h.video.release();
                h.video.setVisibility(View.GONE);
                h.photo.setVisibility(View.VISIBLE);
                images.load(item.imageUrl, h.photo, screenW);
            }

            bindLike(h.likeBtn, item);
            h.downloadBtn.setVisibility(item.isVideo ? View.VISIBLE : View.GONE);
            if (item.caption != null && !item.caption.isEmpty()) {
                h.caption.setVisibility(View.VISIBLE);
                h.caption.setText(item.username + "  " + item.caption);
            } else {
                h.caption.setVisibility(View.GONE);
            }

            // Preload next 3 upcoming uploads (images/posters)
            for (int k = 1; k <= 3; k++) {
                int ni = pos + k;
                if (ni < homeItems.size()) {
                    MediaItem next = homeItems.get(ni);
                    images.preload(next.imageUrl, screenW);
                    images.preload(next.userAvatar, dp(32));
                }
            }
            return convertView;
        }

        private void bindLike(TextView tv, MediaItem item) {
            if (item.hideLikeCount) {
                tv.setText(item.hasLiked ? "♥ Liked" : "♡ Like");
            } else {
                tv.setText((item.hasLiked ? "♥ " : "♡ ") + formatCount(item.likeCount) + " likes");
            }
            tv.setTextColor(item.hasLiked ? 0xFFE1306C : Color.WHITE);
        }
    }

    private final class ExploreAdapter extends BaseAdapter {
        private final int cellSize = (screenW - dp(4)) / 3;

        @Override
        public int getCount() { return exploreItems.size(); }

        @Override
        public MediaItem getItem(int pos) { return exploreItems.get(pos); }

        @Override
        public long getItemId(int pos) { return pos; }

        @Override
        public View getView(int pos, View convertView, ViewGroup parent) {
            FrameLayout cell;
            ImageView iv;
            TextView badge;
            if (convertView == null) {
                cell = new FrameLayout(MainActivity.this);
                cell.setLayoutParams(new AbsListView.LayoutParams(cellSize, cellSize));
                cell.setBackgroundColor(0xFF151515);
                iv = new ImageView(MainActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                cell.addView(iv, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

                badge = new TextView(MainActivity.this);
                badge.setText("▶");
                badge.setTextColor(Color.WHITE);
                badge.setTextSize(12);
                badge.setPadding(dp(4), dp(2), dp(6), dp(2));
                cell.addView(badge, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END));
                cell.setTag(new View[]{iv, badge});
            } else {
                cell = (FrameLayout) convertView;
                View[] views = (View[]) cell.getTag();
                iv = (ImageView) views[0];
                badge = (TextView) views[1];
            }

            MediaItem item = exploreItems.get(pos);
            images.load(item.imageUrl, iv, cellSize);
            badge.setVisibility(item.isVideo ? View.VISIBLE : View.GONE);
            return cell;
        }
    }

    private void setFullscreen(boolean enable) {
        isFullscreen = enable;
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = enable
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
            getWindow().setAttributes(lp);
        }
        int uiFlags = enable
                ? (View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
                : View.SYSTEM_UI_FLAG_VISIBLE;
        getWindow().getDecorView().setSystemUiVisibility(uiFlags);
        if (navBar != null) navBar.setVisibility(enable ? View.GONE : View.VISIBLE);
        if (navDivider != null) navDivider.setVisibility(enable ? View.GONE : View.VISIBLE);
        if (homeTopBar != null) homeTopBar.setVisibility(enable ? View.GONE : View.VISIBLE);
        if (reelsFsIcon != null) {
            reelsFsIcon.setImageResource(enable ? R.drawable.ic_fullscreen_exit : R.drawable.ic_fullscreen);
        }
        if (exitFsPill != null) {
            exitFsPill.setVisibility(enable && currentTab != TAB_REELS ? View.VISIBLE : View.GONE);
        }
    }

    private void enableHighRefreshRate() {
        Display display = getWindowManager().getDefaultDisplay();
        if (display == null) return;
        Display.Mode current = display.getMode();
        Display.Mode best = current;
        for (Display.Mode m : display.getSupportedModes()) {
            if (m.getPhysicalWidth() == current.getPhysicalWidth()
                    && m.getPhysicalHeight() == current.getPhysicalHeight()
                    && m.getRefreshRate() > best.getRefreshRate()) {
                best = m;
            }
        }
        if (best.getModeId() != current.getModeId()) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.preferredDisplayModeId = best.getModeId();
            getWindow().setAttributes(lp);
        }
    }

    private boolean checkPendingCheckpoint() {
        String cp = IgApi.pendingCheckpointUrl;
        if (cp != null && !checkpointOpen) {
            IgApi.pendingCheckpointUrl = null;
            checkpointOpen = true;
            Intent i = new Intent(this, WebActivity.class);
            i.putExtra(WebActivity.EXTRA_URL, cp);
            startActivityForResult(i, CHECKPOINT_REQ);
            return true;
        }
        return false;
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == CHECKPOINT_REQ) {
            checkpointOpen = false;
            loadInitialData();
            return;
        }
        if (req == LOGIN_REQ && IgApi.isLoggedIn()) {
            loadInitialData();
            return;
        }
        super.onActivityResult(req, res, data);
    }

    @Override
    public void onBackPressed() {
        if (isFullscreen) {
            setFullscreen(false);
            return;
        }
        if (modalOverlay.getVisibility() == View.VISIBLE) {
            closeModal();
            return;
        }
        if (currentTab != TAB_HOME) {
            showTab(TAB_HOME);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        pauseAllVideo();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (modalOverlay.getVisibility() == View.VISIBLE && modalVideo != null) {
            modalVideo.resume();
        } else if (currentTab == TAB_REELS && !reelItems.isEmpty()) {
            reelsPlayer.resume();
        } else if (currentTab == TAB_HOME) {
            main.postDelayed(this::autoPlayVisibleHomeVideo, 100);
        }
    }

    @Override
    protected void onDestroy() {
        if (reelsPlayer != null) reelsPlayer.release();
        if (activeHomeVideo != null) activeHomeVideo.release();
        if (modalVideo != null) modalVideo.release();
        io.shutdownNow();
        super.onDestroy();
    }
}
