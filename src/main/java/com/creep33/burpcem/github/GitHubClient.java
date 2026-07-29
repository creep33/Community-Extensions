package com.creep33.burpcem.github;

import com.creep33.burpcem.model.AssetInfo;
import com.creep33.burpcem.model.ReleaseInfo;
import com.creep33.burpcem.model.RepoRef;
import com.creep33.burpcem.store.Settings;
import com.creep33.burpcem.util.BuildInfo;
import com.creep33.burpcem.util.Json;
import com.creep33.burpcem.util.Log;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Talks to the GitHub REST API and downloads files.
 *
 * <p>Redirects are followed by hand ({@link HttpClient.Redirect#NEVER}) so that
 * every hop can be checked against {@link HostAllowlist} and so that the
 * Authorization header is dropped before leaving GitHub's own hosts.</p>
 */
public final class GitHubClient {

    private static final String API_ROOT = "https://api.github.com";
    private static final int MAX_REDIRECTS = 5;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);

    /** Reported to the caller so a download can be cancelled or shown as progress. */
    public interface ProgressListener {
        void onProgress(long bytesRead, long totalBytes);

        default boolean isCancelled() {
            return false;
        }
    }

    /** Result of {@link #download}. */
    public static final class DownloadResult {
        private final long bytes;
        private final String sha256;

        DownloadResult(long bytes, String sha256) {
            this.bytes = bytes;
            this.sha256 = sha256;
        }

        public long bytes() {
            return bytes;
        }

        public String sha256() {
            return sha256;
        }
    }

    private final Settings settings;
    private final EtagCache etagCache;
    private final Log log;
    private final HttpClient http;

    private volatile RateLimitInfo lastRateLimit = RateLimitInfo.unknown();

    public GitHubClient(Settings settings, EtagCache etagCache, Log log) {
        this.settings = settings;
        this.etagCache = etagCache;
        this.log = log;
        this.http = buildClient(settings);
    }

    private static HttpClient buildClient(Settings settings) {
        HttpClient.Builder builder = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(CONNECT_TIMEOUT);
        if (settings.hasProxy()) {
            builder.proxy(ProxySelector.of(new InetSocketAddress(settings.proxyHost(), settings.proxyPort())));
        }
        return builder.build();
    }

    public RateLimitInfo lastRateLimit() {
        return lastRateLimit;
    }

    // ---------------------------------------------------------------- API calls

    /** Repository metadata. Used to resolve the default branch and description. */
    public JsonObject repository(RepoRef ref) throws GitHubException {
        return apiGetObject("/repos/" + ref.owner() + "/" + ref.repo());
    }

    public String defaultBranch(RepoRef ref) throws GitHubException {
        return Json.optString(repository(ref), "default_branch", "main");
    }

    /**
     * Most recent release. GitHub's {@code /releases/latest} skips prereleases,
     * so when they are wanted the list endpoint is used and ordered by
     * publication date.
     */
    public Optional<ReleaseInfo> latestRelease(RepoRef ref, boolean includePrereleases) throws GitHubException {
        List<ReleaseInfo> releases = listReleases(ref, 30);
        return releases.stream()
                .filter(release -> !release.draft())
                .filter(release -> includePrereleases || !release.prerelease())
                .findFirst();
    }

    /** Releases, newest first. Drafts are included; callers filter them out. */
    public List<ReleaseInfo> listReleases(RepoRef ref, int perPage) throws GitHubException {
        String path = "/repos/" + ref.owner() + "/" + ref.repo() + "/releases?per_page=" + Math.min(perPage, 100);
        JsonElement element = apiGet(path);
        if (element == null || !element.isJsonArray()) {
            return List.of();
        }
        List<ReleaseInfo> releases = new ArrayList<>();
        for (JsonElement item : element.getAsJsonArray()) {
            if (item.isJsonObject()) {
                releases.add(toRelease(item.getAsJsonObject()));
            }
        }
        releases.sort(Comparator.comparing(ReleaseInfo::publishedAt,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return releases;
    }

    /** HEAD commit SHA of a branch. */
    public String latestCommitSha(RepoRef ref, String branch) throws GitHubException {
        String path = "/repos/" + ref.owner() + "/" + ref.repo()
                + "/commits/" + encodePathSegment(branch);
        JsonObject commit = apiGetObject(path);
        String sha = Json.optString(commit, "sha", null);
        if (sha == null) {
            throw new GitHubException("No commit found on branch " + branch + " of " + ref.slug());
        }
        return sha;
    }

    /**
     * Every file in the repository tree at {@code ref} whose name ends with one
     * of {@code suffixes}. Used to offer the candidate {@code .py}/{@code .rb}
     * entry points when adding a script extension.
     */
    public List<String> listRepoFiles(RepoRef ref, String gitRef, List<String> suffixes) throws GitHubException {
        String path = "/repos/" + ref.owner() + "/" + ref.repo()
                + "/git/trees/" + encodePathSegment(gitRef) + "?recursive=1";
        JsonObject tree = apiGetObject(path);
        List<String> files = new ArrayList<>();
        JsonElement entries = tree.get("tree");
        if (entries != null && entries.isJsonArray()) {
            for (JsonElement item : entries.getAsJsonArray()) {
                if (!item.isJsonObject()) {
                    continue;
                }
                JsonObject node = item.getAsJsonObject();
                if (!"blob".equals(Json.optString(node, "type", ""))) {
                    continue;
                }
                String filePath = Json.optString(node, "path", "");
                for (String suffix : suffixes) {
                    if (filePath.toLowerCase(java.util.Locale.ROOT).endsWith(suffix)) {
                        files.add(filePath);
                        break;
                    }
                }
            }
        }
        if (Json.optBoolean(tree, "truncated", false)) {
            log.warn("Repository tree for " + ref.slug() + " was truncated by GitHub; "
                    + "some files may not be listed.");
        }
        files.sort(Comparator.naturalOrder());
        return files;
    }

    /**
     * Zip of the whole repository at {@code gitRef}. Used for script extensions,
     * which need their sibling modules alongside the entry point.
     */
    public String repoArchiveUrl(RepoRef ref, String gitRef) {
        return "https://codeload.github.com/" + ref.owner() + "/" + ref.repo()
                + "/zip/" + encodePathSegment(gitRef);
    }

    /** Raw download URL for a file checked into the repository. */
    public String rawFileUrl(RepoRef ref, String gitRef, String filePath) {
        StringBuilder encoded = new StringBuilder();
        for (String segment : filePath.split("/")) {
            if (segment.isEmpty()) {
                continue;
            }
            if (encoded.length() > 0) {
                encoded.append('/');
            }
            encoded.append(encodePathSegment(segment));
        }
        return "https://raw.githubusercontent.com/" + ref.owner() + "/" + ref.repo()
                + "/" + encodePathSegment(gitRef) + "/" + encoded;
    }

    // ---------------------------------------------------------------- download

    /**
     * Streams {@code url} into {@code target}, hashing as it goes.
     *
     * @param maxBytes hard ceiling; the transfer is aborted and the partial file
     *                 deleted when it is exceeded
     */
    public DownloadResult download(String url, Path target, long maxBytes, ProgressListener listener)
            throws GitHubException, IOException {
        URI uri = URI.create(url);
        HttpResponse<InputStream> response = send(uri, HttpResponse.BodyHandlers.ofInputStream(), true);
        if (response.statusCode() != 200) {
            drain(response.body());
            throw new GitHubException("Download of " + url + " failed with HTTP " + response.statusCode());
        }

        long expected = response.headers().firstValueAsLong("content-length").orElse(-1L);
        if (expected > maxBytes) {
            drain(response.body());
            throw new GitHubException("Refusing to download " + url + ": " + expected
                    + " bytes exceeds the configured limit of " + maxBytes + " bytes");
        }

        Files.createDirectories(target.getParent());
        MessageDigest digest = newSha256();
        long total = 0;
        try (InputStream in = response.body();
             OutputStream out = Files.newOutputStream(target,
                     StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                if (listener != null && listener.isCancelled()) {
                    throw new IOException("Download cancelled");
                }
                total += read;
                if (total > maxBytes) {
                    throw new IOException("Download exceeded the configured limit of " + maxBytes + " bytes");
                }
                digest.update(buffer, 0, read);
                out.write(buffer, 0, read);
                if (listener != null) {
                    listener.onProgress(total, expected);
                }
            }
        } catch (IOException e) {
            Files.deleteIfExists(target);
            throw e;
        }
        return new DownloadResult(total, HexFormat.of().formatHex(digest.digest()));
    }

    // ---------------------------------------------------------------- internals

    private JsonObject apiGetObject(String path) throws GitHubException {
        JsonElement element = apiGet(path);
        if (element == null || !element.isJsonObject()) {
            throw new GitHubException("Unexpected response from GitHub for " + path);
        }
        return element.getAsJsonObject();
    }

    private JsonElement apiGet(String path) throws GitHubException {
        String url = API_ROOT + path;
        EtagCache.Entry cached = etagCache.get(url);
        try {
            HttpResponse<String> response = send(URI.create(url), HttpResponse.BodyHandlers.ofString(
                    StandardCharsets.UTF_8), false, cached == null ? null : cached.etag());
            lastRateLimit = RateLimitInfo.from(response.headers());

            int status = response.statusCode();
            if (status == 304 && cached != null) {
                return Json.parse(cached.body());
            }
            if (status == 200) {
                String body = response.body();
                response.headers().firstValue("etag")
                        .ifPresent(etag -> etagCache.put(url, etag, body));
                return Json.parse(body);
            }
            throw describeFailure(url, status, response.body());
        } catch (IOException e) {
            throw new GitHubException("Could not reach GitHub for " + path + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GitHubException("Interrupted while contacting GitHub", e);
        }
    }

    private GitHubException describeFailure(String url, int status, String body) {
        RateLimitInfo limit = lastRateLimit;
        if (status == 403 && limit.isExhausted()) {
            return new GitHubException("GitHub API rate limit reached (" + limit
                    + "). Add a personal access token in Settings to raise it.", null, limit);
        }
        if (status == 404) {
            return new GitHubException("Not found: " + url
                    + " (the repository may be private, renamed, or have no releases)", null, limit);
        }
        if (status == 401) {
            return new GitHubException("GitHub rejected the configured token (HTTP 401).", null, limit);
        }
        String detail = "";
        if (body != null && !body.isBlank()) {
            try {
                JsonElement parsed = Json.parse(body);
                if (parsed.isJsonObject()) {
                    detail = " — " + Json.optString(parsed.getAsJsonObject(), "message", "");
                }
            } catch (RuntimeException ignored) {
                // Body was not JSON; the status code alone has to do.
            }
        }
        return new GitHubException("GitHub returned HTTP " + status + " for " + url + detail, null, limit);
    }

    private <T> HttpResponse<T> send(URI uri, HttpResponse.BodyHandler<T> handler, boolean isDownload)
            throws GitHubException, IOException {
        try {
            return send(uri, handler, isDownload, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GitHubException("Interrupted while contacting GitHub", e);
        }
    }

    /**
     * Sends a request, following redirects manually and validating every hop.
     * The Authorization header is re-evaluated per hop and is never sent to a
     * host outside GitHub proper.
     */
    private <T> HttpResponse<T> send(URI uri, HttpResponse.BodyHandler<T> handler, boolean isDownload, String etag)
            throws GitHubException, IOException, InterruptedException {
        URI current = uri;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HostAllowlist.requireAllowed(current);

            HttpRequest.Builder builder = HttpRequest.newBuilder(current)
                    .GET()
                    .timeout(REQUEST_TIMEOUT)
                    .header("User-Agent", BuildInfo.userAgent())
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("Accept", isDownload ? "application/octet-stream" : "application/vnd.github+json");
            if (etag != null && !etag.isBlank()) {
                builder.header("If-None-Match", etag);
            }
            String token = settings.githubToken();
            if (!token.isEmpty() && HostAllowlist.acceptsCredentials(current)) {
                builder.header("Authorization", "Bearer " + token);
            }

            HttpResponse<T> response = http.send(builder.build(), handler);
            int status = response.statusCode();
            if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308) {
                return response;
            }

            String location = response.headers().firstValue("location")
                    .orElseThrow(() -> new GitHubException("GitHub sent an HTTP " + status
                            + " redirect without a Location header for " + uri));
            if (response.body() instanceof InputStream) {
                drain((InputStream) response.body());
            }
            URI next = current.resolve(location);
            if (!HostAllowlist.isAllowed(next)) {
                throw new GitHubException("Refusing to follow a redirect from " + current
                        + " to " + next + " — the target is not an allowed GitHub host");
            }
            current = next;
        }
        throw new GitHubException("Too many redirects while fetching " + uri);
    }

    private static void drain(InputStream stream) {
        if (stream == null) {
            return;
        }
        try (InputStream in = stream) {
            byte[] buffer = new byte[8192];
            while (in.read(buffer) != -1) {
                // Discard, so the connection can be reused.
            }
        } catch (IOException ignored) {
            // Nothing useful to do when discarding a body we do not want.
        }
    }

    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required but unavailable", e);
        }
    }

    private static String encodePathSegment(String segment) {
        return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static ReleaseInfo toRelease(JsonObject json) {
        List<AssetInfo> assets = new ArrayList<>();
        JsonElement assetArray = json.get("assets");
        if (assetArray != null && assetArray.isJsonArray()) {
            for (JsonElement item : assetArray.getAsJsonArray()) {
                if (!item.isJsonObject()) {
                    continue;
                }
                JsonObject asset = item.getAsJsonObject();
                String name = Json.optString(asset, "name", null);
                String url = Json.optString(asset, "browser_download_url", null);
                if (name != null && url != null) {
                    assets.add(new AssetInfo(name, url, Json.optLong(asset, "size", -1)));
                }
            }
        }
        return new ReleaseInfo(
                Json.optString(json, "tag_name", null),
                Json.optString(json, "name", null),
                Json.optString(json, "published_at", ""),
                Json.optBoolean(json, "prerelease", false),
                Json.optBoolean(json, "draft", false),
                Json.optString(json, "html_url", null),
                assets);
    }
}
