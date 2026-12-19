package com.winlator.cmod.contents;

import com.winlator.cmod.core.Adreno850;
import android.content.Context;
import android.net.Uri;

import com.winlator.cmod.core.RemoteFetch;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public final class RemoteDriverCatalog {
    private RemoteDriverCatalog() {}

    public static final String ENTRY_ID_PREFIX = "remote-driver:";

    public static final class Entry {
        public final String id;
        public final String sourceId;
        public final String repository;
        public final String name;
        public final String url;

        Entry(DriverSource source, String name, String url) {
            this.id = ENTRY_ID_PREFIX + url;
            this.sourceId = source.getId();
            this.repository = source.getName();
            this.name = name;
            this.url = url;
        }
    }

    /** Downloads listed per author, so one huge feed can't bury the others. */
    private static final int MAX_PER_SOURCE = 40;

    /** Downloadable drivers; refreshes the saved list from the network when allowed. */
    public static List<Entry> load(Context context) {
        return load(context, true);
    }

    /**
     * Downloadable drivers from all driver authors (see DriverSources); the download
     * screen filters them by author.
     * allowNetwork=false: saved lists only (instant, offline). Otherwise RemoteFetch decides
     * (online and not fetched in the last minutes -> download, else the saved copy).
     * Entry.repository is the author name. Installing still needs internet;
     * already installed drivers never do.
     */
    public static List<Entry> load(Context context, boolean allowNetwork) {
        ArrayList<Entry> result = new ArrayList<>();
        HashSet<String> seenUrls = new HashSet<>();
        for (DriverSource source : DriverSources.all(context)) {
            if (!"AdrenoTools".equals(source.getCategory())) continue;
            ArrayList<Entry> fromSource = new ArrayList<>();
            for (DriverFeed feed : source.getFeeds()) {
                String url = feed instanceof DriverFeed.Github
                        ? ((DriverFeed.Github) feed).getApiUrl()
                        : ((DriverFeed.Json) feed).getUrl();
                String body = allowNetwork ? RemoteFetch.get(context, url) : RemoteFetch.cached(context, url);
                if (body == null) continue;
                if (feed instanceof DriverFeed.Github) parseGithubReleases(source, body, fromSource);
                else parseJsonFeed(source, body, fromSource);
            }
            int taken = 0;
            for (Entry e : fromSource) {
                if (taken >= MAX_PER_SOURCE) break;
                if (!seenUrls.add(e.url)) continue;
                result.add(e);
                taken++;
            }
        }
        return result;
    }

    private static boolean isHttpUrl(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme();
            int port = uri.getPort();
            return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && uri.getHost() != null && (port == -1 || (port > 0 && port <= 65535));
        } catch (URISyntaxException ignored) {
            return false;
        }
    }

    /** Bannerlator / Winlator contents format: [{"verName": "...", "remoteUrl": "...zip"}]. */
    private static void parseJsonFeed(DriverSource source, String body, List<Entry> result) {
        try {
            JSONArray array = new JSONArray(body);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) continue;
                String url = o.optString("remoteUrl", "").trim();
                if (!isHttpUrl(url) || !url.toLowerCase(Locale.ENGLISH).endsWith(".zip")) continue;
                String name = o.optString("verName", "").trim();
                if (name.isEmpty()) name = url.substring(url.lastIndexOf('/') + 1).replaceFirst("(?i)\\.zip$", "");
                result.add(new Entry(source, name, url));
            }
        } catch (Exception ignored) {
        }
    }

    /** GitHub releases API response: every .zip asset of a release is one driver. */
    private static void parseGithubReleases(DriverSource source, String body, List<Entry> result) {
        try {
            boolean deck = Adreno850.SOURCE.equals(source.getId());
            JSONArray releases = new JSONArray(body);
            for (int i = 0; i < releases.length(); i++) {
                JSONObject release = releases.optJSONObject(i);
                if (release == null || release.optBoolean("draft")) continue;
                JSONArray assets = release.optJSONArray("assets");
                if (assets == null) continue;

                String releaseName = release.optString("name", release.optString("tag_name", "")).trim();
                ArrayList<JSONObject> zipAssets = new ArrayList<>();
                for (int j = 0; j < assets.length(); j++) {
                    JSONObject asset = assets.optJSONObject(j);
                    if (asset == null) continue;
                    String url = asset.optString("browser_download_url", "").trim();
                    String assetName = asset.optString("name", "");
                    // The other DD archive combines Linux and Android in nested directories.
                    if (deck && !Adreno850.accepts(assetName)) continue;
                    // Linux (glibc) builds next to the Android ones can't load here.
                    if (isHttpUrl(url) && assetName.toLowerCase(Locale.ENGLISH).endsWith(".zip")
                            && !assetName.toLowerCase(Locale.ENGLISH).contains("glibc")) {
                        zipAssets.add(asset);
                    }
                }

                // Zenithblue distributes the same binary in several emulator-specific layouts.
                if ("builtin:panvk-zenithblue".equals(source.getId())) {
                    String suffix = zipAssets.stream().anyMatch(a -> a.optString("name").endsWith("-adrenotools.zip"))
                            ? "-adrenotools.zip" : ".adpkg.zip";
                    if (zipAssets.stream().anyMatch(a -> a.optString("name").endsWith(suffix)))
                        zipAssets.removeIf(a -> !a.optString("name").endsWith(suffix));
                }
                for (JSONObject asset : zipAssets) {
                    String url = asset.optString("browser_download_url", "").trim();
                    String assetLabel = asset.optString("name", "").replaceFirst("(?i)\\.zip$", "").trim();
                    // One asset: the release title reads best. Several: each asset is its own driver.
                    String name = deck || zipAssets.size() > 1 || "mali".equals(source.getGpu())
                            ? (assetLabel.isEmpty() ? releaseName : assetLabel)
                            : (releaseName.isEmpty() ? assetLabel : releaseName);
                    if ("mali".equals(source.getGpu())) name = name.replaceFirst("(?i)[.]adpkg$", "");
                    if (name.isEmpty()) continue;
                    result.add(new Entry(source, name, url));
                }
            }
        } catch (Exception ignored) {
        }
    }

    /** Like {@link #install(Context, String)}, with progress / pause / cancel under [key] (DownloadTracker). */
    public static String install(Context context, String url, String key) {
        return isHttpUrl(url) ? install(context, url, key, Uri.parse(url).getLastPathSegment()) : "";
    }

    public static String install(Context context, String url, String key, String title) {
        return install(context, url, key, title, 0, "");
    }

    static String install(Context context, String url, String key, String title, long size, String sha256) {
        if (!isHttpUrl(url)) return "";
        File archive = null;
        com.winlator.cmod.core.DownloadTracker.beginComponent(context, key, title != null ? title : "Adreno");
        try {
            archive = File.createTempFile("winz-driver-", ".zip", context.getCacheDir());
            if (!com.winlator.cmod.core.DownloadTracker.download(key, url, archive, false, 0, 0, size)) return "";
            if (!sha256.isEmpty()) {
                if (archive.length() != size) return "";
                byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                        .digest(java.nio.file.Files.readAllBytes(archive.toPath()));
                StringBuilder hex = new StringBuilder(digest.length * 2);
                for (byte value : digest) hex.append(String.format(Locale.ROOT, "%02x", value & 0xff));
                if (!sha256.equalsIgnoreCase(hex.toString())) return "";
            }
            com.winlator.cmod.core.DownloadTracker.installing(key);
            String id = new AdrenotoolsManager(context).installDriver(Uri.fromFile(archive));
            DriverOrigins.record(context, url, id);
            return id;
        } catch (Exception ignored) {
            return "";
        } finally {
            if (archive != null) archive.delete();
            com.winlator.cmod.core.DownloadTracker.finish(key);
        }
    }

    public static String install(Context context, String url) {
        if (!isHttpUrl(url)) return "";
        File archive = new File(context.getCacheDir(), "winz-driver-" + System.nanoTime() + ".zip");
        try (Response response = new OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).build().newCall(new Request.Builder().url(url).build()).execute()) {
            if (!response.isSuccessful() || response.body() == null) return "";
            try (InputStream input = response.body().byteStream(); FileOutputStream output = new FileOutputStream(archive)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            }
            String id = new AdrenotoolsManager(context).installDriver(Uri.fromFile(archive));
            DriverOrigins.record(context, url, id);
            return id;
        } catch (Exception ignored) {
            return "";
        } finally {
            archive.delete();
        }
    }
}
