package de.bankdesk.service.update;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Ein Release auf GitHub, gelesen aus der Antwort von {@code GET /repos/…/releases/latest}.
 *
 * @param notes Release-Notes (Markdown, als Text angezeigt)
 * @param page  Seite des Releases auf GitHub
 */
public record ReleaseInfo(Version version, String tag, LocalDate published, String notes, URI page, List<Asset> assets) {

    public static final String CHECKSUMS = "SHA256SUMS.txt";

    /** Eine Datei des Releases. */
    public record Asset(String name, URI url, long size) {
    }

    static ReleaseInfo parse(String json) throws IOException {
        JsonNode root;
        try {
            root = new ObjectMapper().readTree(json);
        } catch (RuntimeException e) {
            throw new IOException("Antwort von GitHub nicht lesbar", e);
        }
        String tag = root.path("tag_name").asString("");
        Version version = Version.parse(tag).orElseThrow(() -> new IOException("Unbekannte Version im Release: " + tag));
        LocalDate published = null;
        String date = root.path("published_at").asString("");
        if (!date.isBlank()) {
            published = LocalDate.ofInstant(Instant.parse(date), ZoneId.systemDefault());
        }
        List<Asset> assets = new ArrayList<>();
        for (JsonNode asset : root.path("assets")) {
            String url = asset.path("browser_download_url").asString("");
            if (!url.isBlank()) {
                assets.add(new Asset(asset.path("name").asString(""), URI.create(url), asset.path("size").asLong(-1)));
            }
        }
        String page = root.path("html_url").asString("");
        return new ReleaseInfo(version, tag, published, root.path("body").asString("").strip(),
                page.isBlank() ? URI.create(UpdateService.RELEASES_PAGE) : URI.create(page), List.copyOf(assets));
    }

    /** Paket für Betriebssystem, Architektur und Installationsart, z. B. {@code BankDesk-1.1.0-windows-x64.msi}. */
    public Optional<Asset> assetFor(String os, String arch, InstallKind kind) {
        if (!kind.installable()) {
            return Optional.empty();
        }
        String name = "BankDesk-" + version + "-" + os + "-" + arch + kind.suffix();
        return asset(name);
    }

    public Optional<Asset> asset(String name) {
        return assets.stream().filter(asset -> asset.name().equals(name)).findFirst();
    }
}
