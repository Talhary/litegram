package com.litegram.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import org.json.JSONArray;
import org.json.JSONObject;

public final class IgApi {
    private static final String TAG = "LitegramApi";
    private static final String IG_APP_ID = "936619743392459";
    private static final String DOC_STORIES = "38657722893875056";
    public static volatile String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

    private static volatile String fbDtsg = "";
    private static volatile String lsdToken = "";
    private static volatile String cachedHomeHtml = "";
    public static volatile String pendingCheckpointUrl = null;
    private static SharedPreferences prefs;
    private static final LinkedHashSet<String> watchedPks = new LinkedHashSet<>();
    private static final int MAX_WATCHED = 500;

    public static void init(Context ctx) {
        try {
            String ua = WebSettings.getDefaultUserAgent(ctx);
            if (ua != null && !ua.isEmpty()) {
                USER_AGENT = ua.replace("; wv", "");
            }
        } catch (Exception ignored) {
        }
        prefs = ctx.getApplicationContext().getSharedPreferences("litegram_state", Context.MODE_PRIVATE);
        synchronized (watchedPks) {
            watchedPks.clear();
            String saved = prefs.getString("watched_pks", "");
            if (!saved.isEmpty()) {
                for (String pk : saved.split(",")) {
                    if (!pk.isEmpty()) watchedPks.add(pk);
                }
            }
        }
    }

    public static boolean isWatched(String pk) {
        if (pk == null || pk.isEmpty()) return false;
        synchronized (watchedPks) {
            return watchedPks.contains(pk);
        }
    }

    public static void markWatched(String pk) {
        if (pk == null || pk.isEmpty()) return;
        String serialized;
        synchronized (watchedPks) {
            if (!watchedPks.add(pk)) return;
            while (watchedPks.size() > MAX_WATCHED) {
                String oldest = watchedPks.iterator().next();
                watchedPks.remove(oldest);
            }
            StringBuilder sb = new StringBuilder();
            for (String id : watchedPks) {
                if (sb.length() > 0) sb.append(',');
                sb.append(id);
            }
            serialized = sb.toString();
        }
        if (prefs != null) {
            prefs.edit().putString("watched_pks", serialized).apply();
        }
    }

    public static final class PageResult {
        public final List<MediaItem> items = new ArrayList<>();
        public String nextCursor;
        public String error;
    }

    public static final class StoryUser {
        public String pk;
        public String username;
        public String avatarUrl;
        public boolean seen;
    }

    public static boolean isLoggedIn() {
        String c = getCookieHeader();
        return c != null && c.contains("sessionid=");
    }

    public static String getCookieHeader() {
        return CookieManager.getInstance().getCookie("https://www.instagram.com/");
    }

    private static String getCookieValue(String cookies, String name) {
        if (cookies == null) return "";
        for (String part : cookies.split(";")) {
            String p = part.trim();
            if (p.startsWith(name + "=")) {
                return p.substring(name.length() + 1);
            }
        }
        return "";
    }

    private static synchronized void ensureTokens(boolean forceRefresh) {
        if (!forceRefresh && !fbDtsg.isEmpty() && !lsdToken.isEmpty() && !cachedHomeHtml.isEmpty()) return;
        try {
            String html = requestRaw("GET", "https://www.instagram.com/", null, false, null);
            cachedHomeHtml = html;
            Matcher m1 = Pattern.compile("\"DTSGInitialData\",\\[\\],\\{\"token\":\"([^\"]+)\"").matcher(html);
            if (m1.find()) fbDtsg = m1.group(1);
            if (fbDtsg.isEmpty()) {
                Matcher m1b = Pattern.compile("\"dtsg\":\\{\"token\":\"([^\"]+)\"").matcher(html);
                if (m1b.find()) fbDtsg = m1b.group(1);
            }
            Matcher m2 = Pattern.compile("\"LSD\",\\[\\],\\{\"token\":\"([^\"]+)\"").matcher(html);
            if (m2.find()) lsdToken = m2.group(1);
            if (lsdToken.isEmpty()) {
                Matcher m2b = Pattern.compile("\"lsd\":\"([^\"]+)\"").matcher(html);
                if (m2b.find()) lsdToken = m2b.group(1);
            }
            Log.i(TAG, "Tokens: dtsg=" + (!fbDtsg.isEmpty()) + " lsd=" + (!lsdToken.isEmpty()) + " html=" + html.length());
        } catch (Exception e) {
            Log.e(TAG, "ensureTokens failed: " + e.getMessage());
        }
    }

    private static String request(String method, String urlStr, String formBody, String friendlyName) throws Exception {
        return requestRaw(method, urlStr, formBody, true, friendlyName);
    }

    private static String requestRaw(String method, String urlStr, String formBody, boolean isXhr, String friendlyName) throws Exception {
        String cookies = getCookieHeader();
        String csrf = getCookieValue(cookies, "csrftoken");

        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Accept", isXhr ? "*/*" : "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        conn.setRequestProperty("Accept-Encoding", "gzip");
        conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
        conn.setRequestProperty("Sec-Fetch-Site", "same-origin");
        conn.setRequestProperty("Sec-Fetch-Mode", isXhr ? "cors" : "navigate");
        if (isXhr) {
            conn.setRequestProperty("X-IG-App-ID", IG_APP_ID);
            conn.setRequestProperty("X-ASBD-ID", "129477");
            conn.setRequestProperty("X-IG-WWW-Claim", "0");
            conn.setRequestProperty("X-Requested-With", "XMLHttpRequest");
            conn.setRequestProperty("Origin", "https://www.instagram.com");
            conn.setRequestProperty("Referer", "https://www.instagram.com/");
            if (!lsdToken.isEmpty()) {
                conn.setRequestProperty("X-FB-LSD", lsdToken);
            }
            if (friendlyName != null && !friendlyName.isEmpty()) {
                conn.setRequestProperty("X-FB-Friendly-Name", friendlyName);
            }
            if (!csrf.isEmpty()) {
                conn.setRequestProperty("X-CSRFToken", csrf);
            }
        }
        if (cookies != null && !cookies.isEmpty()) {
            conn.setRequestProperty("Cookie", cookies);
        }

        if ("POST".equals(method) && formBody != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            byte[] bytes = formBody.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
            }
        }

        int code = conn.getResponseCode();
        InputStream raw = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
        if (raw == null) {
            conn.disconnect();
            throw new RuntimeException("HTTP " + code);
        }
        if ("gzip".equalsIgnoreCase(conn.getContentEncoding())) {
            raw = new GZIPInputStream(raw);
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(raw, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
        }
        conn.disconnect();
        String body = sb.toString();
        Log.i(TAG, method + " " + urlStr + " -> HTTP " + code + " (" + body.length() + " chars)");
        if (body.contains("checkpoint_required")) {
            try {
                JSONObject err = new JSONObject(body);
                String cp = err.optString("checkpoint_url", "https://www.instagram.com/challenge/");
                if (cp.startsWith("/")) cp = "https://www.instagram.com" + cp;
                pendingCheckpointUrl = cp;
            } catch (Exception ignored) {
                pendingCheckpointUrl = "https://www.instagram.com/challenge/";
            }
        }
        if (code < 200 || code >= 300) {
            throw new RuntimeException("HTTP " + code + ": " + body.substring(0, Math.min(180, body.length())));
        }
        if (body.startsWith("for (;;);")) {
            body = body.substring(9);
        }
        return body;
    }

    private static String graphql(String endpoint, String friendlyName, String docId, String variablesJson) throws Exception {
        ensureTokens(false);
        StringBuilder form = new StringBuilder();
        form.append("__d=www&__user=0&__a=1&__comet_req=7");
        form.append("&fb_api_caller_class=RelayModern");
        form.append("&fb_api_req_friendly_name=").append(URLEncoder.encode(friendlyName, "UTF-8"));
        form.append("&server_timestamps=true");
        form.append("&doc_id=").append(URLEncoder.encode(docId, "UTF-8"));
        form.append("&variables=").append(URLEncoder.encode(variablesJson, "UTF-8"));
        if (!fbDtsg.isEmpty()) {
            form.append("&fb_dtsg=").append(URLEncoder.encode(fbDtsg, "UTF-8"));
        }
        if (!lsdToken.isEmpty()) {
            form.append("&lsd=").append(URLEncoder.encode(lsdToken, "UTF-8"));
        }
        return request("POST", "https://www.instagram.com" + endpoint, form.toString(), friendlyName);
    }

    public static List<StoryUser> fetchStories() {
        List<StoryUser> out = new ArrayList<>();
        try {
            String body = graphql(
                    "/api/graphql",
                    "PolarisStoriesV3TrayContainerQuery",
                    DOC_STORIES,
                    "{\"data\":{\"is_following_feed\":false,\"reason\":\"web_home\"}}"
            );
            JSONObject root = new JSONObject(body);
            JSONObject data = root.optJSONObject("data");
            JSONObject container = data != null ? data.optJSONObject("xdt_api__v1__feed__reels_tray") : root;
            JSONArray tray = container != null ? container.optJSONArray("tray") : null;
            if (tray == null) return out;
            for (int i = 0; i < tray.length(); i++) {
                JSONObject item = tray.optJSONObject(i);
                if (item == null) continue;
                JSONObject user = item.optJSONObject("user");
                if (user == null) continue;
                StoryUser su = new StoryUser();
                su.pk = user.optString("pk");
                su.username = user.optString("username");
                su.avatarUrl = user.optString("profile_pic_url");
                su.seen = item.optLong("seen", 0) >= item.optLong("latest_reel_media", 1);
                if (!su.username.isEmpty()) out.add(su);
            }
            Log.i(TAG, "fetchStories parsed " + out.size() + " stories");
        } catch (Exception e) {
            Log.e(TAG, "fetchStories failed: " + e.getMessage());
        }
        return out;
    }

    public static PageResult fetchHomeFeed(String maxId) {
        PageResult res = new PageResult();
        try {
            ensureTokens(false);
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            if (maxId == null && !cachedHomeHtml.isEmpty()) {
                extractEmbeddedJsonFeed(cachedHomeHtml, "xdt_api__v1__feed__timeline__connection", res, false);
                for (MediaItem m : res.items) seen.add(m.pk);
                Log.i(TAG, "fetchHomeFeed SSR parsed " + res.items.size() + " items");
            }
            if (maxId != null || res.items.size() < 8) {
                String cursor = maxId;
                for (int attempt = 0; attempt < 2 && res.items.size() < 10; attempt++) {
                    PageResult exp = fetchExplore(cursor);
                    cursor = exp.nextCursor;
                    for (MediaItem m : exp.items) {
                        if (!isWatched(m.pk) && seen.add(m.pk)) res.items.add(m);
                    }
                    if (cursor == null || cursor.isEmpty()) break;
                }
                res.nextCursor = cursor;
                Log.i(TAG, "fetchHomeFeed total " + res.items.size() + " items, next=" + (cursor != null));
            }
        } catch (Exception e) {
            Log.e(TAG, "fetchHomeFeed failed: " + e.getMessage());
            res.error = e.getMessage();
        }
        return res;
    }

    public static PageResult fetchReels(String maxId) {
        PageResult res = new PageResult();
        try {
            ensureTokens(false);
            java.util.HashSet<String> batchSeen = new java.util.HashSet<>();
            if (maxId == null) {
                try {
                    String reelsHtml = requestRaw("GET", "https://www.instagram.com/reels/", null, false, null);
                    PageResult ssr = new PageResult();
                    extractEmbeddedJsonFeed(reelsHtml, "xdt_api__v1__clips__home__connection_v2", ssr, true);
                    for (MediaItem mi : ssr.items) {
                        if (!isWatched(mi.pk) && batchSeen.add(mi.pk)) res.items.add(mi);
                    }
                    Log.i(TAG, "fetchReels SSR unseen=" + res.items.size());
                } catch (Exception ignored) {
                }
            }
            // Pull/paginate fresh 720p clips with real session_paging_token; auto-advance if page mostly watched
            String cursor = maxId;
            for (int attempt = 0; attempt < 3 && res.items.size() < 6; attempt++) {
                PageResult exp = fetchExplore(cursor);
                cursor = exp.nextCursor;
                for (MediaItem mi : exp.items) {
                    if (mi.isVideo && !isWatched(mi.pk) && batchSeen.add(mi.pk)) {
                        res.items.add(mi);
                    }
                }
                if (cursor == null || cursor.isEmpty()) break;
            }
            res.nextCursor = cursor;
            Log.i(TAG, "fetchReels total unseen=" + res.items.size() + " next=" + (cursor != null));
        } catch (Exception e) {
            Log.e(TAG, "fetchReels failed: " + e.getMessage());
            res.error = e.getMessage();
        }
        return res;
    }

    public static PageResult fetchExplore(String maxId) {
        PageResult res = new PageResult();
        try {
            ensureTokens(false);
            String url = "https://www.instagram.com/api/v1/discover/topical_explore/?is_prefetch=false&module=explore_popular&is_nonpersonalized_explore=false";
            if (maxId != null && !maxId.isEmpty() && !"0".equals(maxId) && !maxId.startsWith("explore:")) {
                String enc = URLEncoder.encode(maxId, "UTF-8");
                url += "&max_id=" + enc + "&session_paging_token=" + enc;
            }
            String body = request("GET", url, null, null);
            JSONObject root = new JSONObject(body);
            if (root.optBoolean("more_available", false)) {
                String cursor = root.optString("max_id", "");
                if (cursor.isEmpty() || "null".equals(cursor) || "0".equals(cursor)) {
                    cursor = root.optString("next_max_id", "");
                }
                if (!cursor.isEmpty() && !"null".equals(cursor) && !"0".equals(cursor)) {
                    res.nextCursor = cursor;
                }
            }
            JSONArray sections = root.optJSONArray("sectional_items");
            if (sections != null) {
                for (int i = 0; i < sections.length(); i++) {
                    JSONObject sec = sections.optJSONObject(i);
                    if (sec == null) continue;
                    JSONObject lc = sec.optJSONObject("layout_content");
                    if (lc == null) continue;
                    collectExploreMedias(lc.optJSONArray("medias"), res.items);
                    collectExploreMedias(lc.optJSONArray("fill_items"), res.items);
                    JSONObject oneByTwo = lc.optJSONObject("one_by_two_item");
                    if (oneByTwo != null) {
                        JSONObject clips = oneByTwo.optJSONObject("clips");
                        if (clips != null) collectExploreMedias(clips.optJSONArray("items"), res.items);
                    }
                    JSONObject twoByTwo = lc.optJSONObject("two_by_two_item");
                    if (twoByTwo != null) {
                        JSONObject clips = twoByTwo.optJSONObject("clips");
                        if (clips != null) collectExploreMedias(clips.optJSONArray("items"), res.items);
                    }
                }
            }
            Log.i(TAG, "fetchExplore parsed " + res.items.size() + " items, next=" + res.nextCursor);
        } catch (Exception e) {
            Log.e(TAG, "fetchExplore failed: " + e.getMessage());
            res.error = e.getMessage();
        }
        return res;
    }

    public static boolean toggleLike(String pk, boolean like) {
        try {
            ensureTokens(false);
            String action = like ? "like" : "unlike";
            request("POST", "https://www.instagram.com/api/v1/web/likes/" + pk + "/" + action + "/", "", null);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "toggleLike failed: " + e.getMessage());
            return false;
        }
    }

    /**
     * Extracts a JSON object keyed by `marker` from Instagram's SSR HTML script tags.
     */
    private static void extractEmbeddedJsonFeed(String html, String marker, PageResult res, boolean videosOnly) {
        int idx = html.indexOf("\"" + marker + "\":");
        if (idx < 0) return;
        int start = html.indexOf('{', idx + marker.length() + 2);
        if (start < 0) return;
        int depth = 0;
        boolean inStr = false;
        boolean esc = false;
        int end = -1;
        for (int i = start; i < html.length(); i++) {
            char c = html.charAt(i);
            if (inStr) {
                if (esc) {
                    esc = false;
                } else if (c == '\\') {
                    esc = true;
                } else if (c == '"') {
                    inStr = false;
                }
            } else {
                if (c == '"') {
                    inStr = true;
                } else if (c == '{') {
                    depth++;
                } else if (c == '}') {
                    depth--;
                    if (depth == 0) {
                        end = i + 1;
                        break;
                    }
                }
            }
        }
        if (end <= start) return;
        try {
            JSONObject conn = new JSONObject(html.substring(start, end));
            JSONArray edges = conn.optJSONArray("edges");
            if (edges != null) {
                for (int i = 0; i < edges.length(); i++) {
                    JSONObject edge = edges.optJSONObject(i);
                    JSONObject node = edge != null ? edge.optJSONObject("node") : null;
                    JSONObject media = node != null ? node.optJSONObject("media") : null;
                    if (media == null) continue;
                    if (media.has("injected") && !media.isNull("injected")) continue;
                    MediaItem mi = parseMedia(media);
                    if (mi != null && (!videosOnly || mi.isVideo)) res.items.add(mi);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "SSR parse " + marker + " failed: " + e.getMessage());
        }
    }

    private static void collectExploreMedias(JSONArray arr, List<MediaItem> out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            JSONObject media = o.optJSONObject("media");
            if (media == null) continue;
            MediaItem mi = parseMedia(media);
            if (mi != null) out.add(mi);
        }
    }

    private static MediaItem parseMedia(JSONObject m) {
        MediaItem mi = new MediaItem();
        mi.pk = m.optString("pk");
        mi.id = m.optString("id");
        if (mi.pk.isEmpty()) return null;

        JSONObject user = m.optJSONObject("user");
        if (user != null) {
            mi.username = user.optString("username");
            mi.userAvatar = user.optString("profile_pic_url");
        }
        JSONObject cap = m.optJSONObject("caption");
        mi.caption = cap != null ? cap.optString("text", "") : "";
        mi.likeCount = m.optInt("like_count", 0);
        int fbLikes = m.optInt("fb_like_count", 0);
        if (fbLikes > 0) mi.likeCount += fbLikes;
        mi.hideLikeCount = m.optBoolean("like_and_view_counts_disabled", false) || mi.likeCount < 0;
        mi.hasLiked = m.optBoolean("has_liked", false);

        JSONObject mediaSrc = m;
        JSONArray carousel = m.optJSONArray("carousel_media");
        if (carousel != null && carousel.length() > 0) {
            JSONObject first = carousel.optJSONObject(0);
            if (first != null) mediaSrc = first;
        }

        JSONObject imgObj = mediaSrc.optJSONObject("image_versions2");
        if (imgObj != null) {
            JSONArray cands = imgObj.optJSONArray("candidates");
            if (cands != null && cands.length() > 0) {
                JSONObject best = cands.optJSONObject(0);
                if (best != null) {
                    mi.imageUrl = best.optString("url");
                    mi.width = best.optInt("width", 1080);
                    mi.height = best.optInt("height", 1080);
                }
            }
        }

        JSONArray vids = mediaSrc.optJSONArray("video_versions");
        if (vids != null && vids.length() > 0) {
            JSONObject bestV = null;
            int bestArea = -1;
            for (int i = 0; i < vids.length(); i++) {
                JSONObject v = vids.optJSONObject(i);
                if (v == null) continue;
                String u = v.optString("url");
                if (u == null || u.isEmpty()) continue;
                int area = v.optInt("width", 0) * v.optInt("height", 0);
                if (bestV == null || area > bestArea) {
                    bestV = v;
                    bestArea = area;
                }
            }
            if (bestV != null) {
                mi.videoUrl = bestV.optString("url");
                mi.isVideo = true;
                if (mi.width <= 0) mi.width = bestV.optInt("width", 720);
                if (mi.height <= 0) mi.height = bestV.optInt("height", 1280);
            }
        }

        if ((mi.imageUrl == null || mi.imageUrl.isEmpty()) && !mi.isVideo) return null;
        return mi;
    }
}
