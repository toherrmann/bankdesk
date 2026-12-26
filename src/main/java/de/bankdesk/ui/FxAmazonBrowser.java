package de.bankdesk.ui;

import de.bankdesk.bank.UserCancelledException;
import de.bankdesk.bank.amazon.AmazonBrowser;
import de.bankdesk.bank.amazon.AmazonPage;
import de.bankdesk.bank.amazon.AmazonProbe;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.concurrent.Worker;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.Stage;
import javafx.util.Duration;
import lombok.extern.slf4j.Slf4j;
import org.kordamp.ikonli.javafx.FontIcon;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * {@link AmazonBrowser} mit einer WebView in einem eigenen Fenster. Das Fenster bleibt unsichtbar, solange BankDesk
 * nur Seiten liest; zur Anmeldung (oder bei einem Captcha) erscheint es, der Benutzer meldet sich selbst an.
 * BankDesk liest keine Eingabefelder. Die Anmeldung (Cookies) liegt nur im Speicher der WebView und gilt bis zum
 * Programmende; nichts davon wird gespeichert oder geloggt.
 *
 * <p>Nicht in Tests: Die WebView läuft auf der Headless-Plattform nicht. Die Logik steckt im {@code AmazonConnector}.
 */
@Slf4j
@Component
@Profile("fints")
public class FxAmazonBrowser implements AmazonBrowser {

    /** Abstand der Prüfungen, ob nachgeladene Inhalte (Skripte) da sind. */
    private static final Duration SETTLE = Duration.millis(500);
    /** Höchstens so viele Prüfungen (rund 16 s), dann gilt die Seite als fertig. */
    private static final int SETTLE_MAX = 32;
    private static final long LOAD_TIMEOUT_SECONDS = 90;

    /** DOM-Gerüst ohne Text für die Strukturprobe: Tags, IDs, Klassen, Links ohne Parameter, Formularfelder. */
    private static final String STRUCTURE_SCRIPT = """
            (function(){var out=[];function walk(n,d){if(d>40||n.nodeType!==1)return;
            var t=n.tagName.toLowerCase();if(t==='script'||t==='style'||t==='noscript'||t==='svg')return;
            var s=t;if(n.id)s+='#'+n.id;
            if(typeof n.className==='string'&&n.className.trim())s+='.'+n.className.trim().split(/\\s+/).join('.');
            if(t==='a'&&n.getAttribute('href'))s+=' href='+n.getAttribute('href').split('?')[0];
            if(t==='form'&&n.getAttribute('action'))s+=' action='+n.getAttribute('action').split('?')[0];
            if(t==='input'||t==='button'||t==='select'){if(n.getAttribute('name'))s+=' name='+n.getAttribute('name');
            if(n.getAttribute('type'))s+=' type='+n.getAttribute('type');}
            out.push(new Array(d+1).join('  ')+s);
            for(var c=n.firstElementChild;c;c=c.nextElementSibling)walk(c,d+1);}
            if(document.body)walk(document.body,0);return out.join('\\n');})()""";

    private final AmazonProbe probe;
    /** Hintergrund-Browser für {@link #openAll}, nur im FX-Thread benutzt. */
    private final List<WebEngine> background = new ArrayList<>();
    private Stage stage;
    private WebEngine engine;
    private Label title;
    private Label hint;
    /** Abbruch durch den Benutzer, während das Fenster beim Nachladen offen ist. */
    private volatile boolean cancelled;

    public FxAmazonBrowser(AmazonProbe probe) {
        this.probe = probe;
    }

    @Override
    public AmazonPage open(URI url) {
        CompletableFuture<AmazonPage> loaded = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                ensureStage();
                whenLoaded(loaded, null);
                engine.load(url.toString());
            } catch (RuntimeException e) {
                loaded.completeExceptionally(e);
            }
        });
        return await(loaded, true);
    }

    @Override
    public AmazonPage requestLogin(URI target) {
        CompletableFuture<AmazonPage> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                ensureStage();
                cancelled = false;
                showLogin();
                whenLoaded(done, target.getPath());
                stage.setOnCloseRequest(e -> done.completeExceptionally(new UserCancelledException()));
                stage.show();
                stage.toFront();
            } catch (RuntimeException e) {
                done.completeExceptionally(e);
            }
        });
        // Kein Zeitlimit: Anmeldung mit 2FA dauert so lange, wie der Benutzer braucht.
        try {
            return await(done, false);
        } finally {
            Platform.runLater(() -> {
                if (stage != null) {
                    stage.setOnCloseRequest(null);
                    stage.hide();
                }
            });
        }
    }

    @Override
    public Optional<AmazonPage> click(List<String> labels) {
        CompletableFuture<Optional<AmazonPage>> changed = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                String before = text();
                Object outcome = engine.executeScript(clickScript(labels));
                if (!"clicked".equals(outcome)) {
                    changed.complete(Optional.empty());
                    return;
                }
                waitForChange(before, changed, 0, 60, () -> { });
            } catch (RuntimeException e) {
                changed.completeExceptionally(e);
            }
        });
        return awaitOptional(changed);
    }

    private static Optional<AmazonPage> awaitOptional(CompletableFuture<Optional<AmazonPage>> changed) {
        try {
            return changed.get(LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abruf wurde unterbrochen.", e);
        } catch (TimeoutException e) {
            throw new IllegalStateException("Amazon antwortet nicht (Zeitüberschreitung).", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Die Amazon-Seite ließ sich nicht laden.", e.getCause());
        }
    }

    /**
     * Prüft alle 0,5 s, ob die Seite fertig geladen ist und einen anderen Text zeigt; nach {@code max} Prüfungen:
     * unverändert. {@code onPoll} läuft bei jeder zweiten Prüfung (z. B. erneut scrollen).
     */
    private void waitForChange(String before, CompletableFuture<Optional<AmazonPage>> changed, int attempt, int max,
                               Runnable onPoll) {
        PauseTransition poll = new PauseTransition(Duration.millis(500));
        poll.setOnFinished(e -> {
            try {
                boolean loading = engine.getLoadWorker().isRunning();
                if (!loading && !text().equals(before)) {
                    CompletableFuture<AmazonPage> stable = new CompletableFuture<>();
                    stable.whenComplete((page, error) -> {
                        if (error != null) {
                            changed.completeExceptionally(error);
                        } else {
                            changed.complete(Optional.of(page));
                        }
                    });
                    whenStable(stable, "", 0);
                } else if (cancelled || attempt >= max) {
                    log.info("Amazon: Seite hat sich nach dem Blättern nicht geändert.");
                    changed.complete(Optional.empty());
                } else {
                    if (attempt % 2 == 1) {
                        onPoll.run();
                    }
                    waitForChange(before, changed, attempt + 1, max, onPoll);
                }
            } catch (RuntimeException ex) {
                changed.completeExceptionally(ex);
            }
        });
        poll.play();
    }

    private String text() {
        return text(engine);
    }

    private static String text(WebEngine webEngine) {
        Object text = webEngine.executeScript("document.body ? document.body.innerText : ''");
        return text == null ? "" : text.toString();
    }

    /** Klickt das erste nicht gesperrte Element mit einem der Texte; liefert "clicked", "disabled" oder "none". */
    static String clickScript(List<String> labels) {
        StringBuilder array = new StringBuilder("[");
        for (String label : labels) {
            array.append(array.length() > 1 ? "," : "").append('\'')
                    .append(label.replace("\\", "\\\\").replace("'", "\\'")).append('\'');
        }
        array.append(']');
        return "(function(labels){var els=document.querySelectorAll("
                + "'a,button,input[type=submit],input[type=button],span.a-button-text,[role=button]');"
                + "for(var i=0;i<els.length;i++){var e=els[i];var t=(e.innerText||e.value||'').trim();"
                + "if(labels.indexOf(t)<0)continue;"
                + "var p=e.closest?e.closest('.a-disabled,[aria-disabled=true]'):null;"
                + "if(e.disabled||p)return 'disabled';e.click();return 'clicked';}return 'none';})("
                + array + ")";
    }

    /**
     * Vervollständigt {@code result}, sobald eine Seite fertig geladen ist (mit {@code targetPath}: erst eine Seite
     * unter diesem Pfad, Zwischenseiten der Anmeldung zählen nicht).
     */
    private void whenLoaded(CompletableFuture<AmazonPage> result, String targetPath) {
        ChangeListener<Worker.State> listener = new ChangeListener<>() {
            @Override
            public void changed(javafx.beans.value.ObservableValue<? extends Worker.State> o, Worker.State old,
                                Worker.State state) {
                if (result.isDone()) {
                    engine.getLoadWorker().stateProperty().removeListener(this);
                    return;
                }
                if (state == Worker.State.FAILED && targetPath == null) {
                    engine.getLoadWorker().stateProperty().removeListener(this);
                    result.completeExceptionally(new IllegalStateException("Die Amazon-Seite ließ sich nicht laden."));
                } else if (state == Worker.State.SUCCEEDED && (targetPath == null || onTarget(targetPath))) {
                    engine.getLoadWorker().stateProperty().removeListener(this);
                    whenStable(result, "", 0);
                }
            }
        };
        engine.getLoadWorker().stateProperty().addListener(listener);
    }

    /**
     * Amazon lädt Listen nach dem Laden der Seite per JavaScript nach: fertig ist die Seite erst, wenn ihr Text bei
     * zwei Prüfungen im Abstand von {@link #SETTLE} gleich bleibt (höchstens {@link #SETTLE_MAX} Prüfungen). Vorher
     * 2 s Abstand; ein vollständiger Abruf dauerte damit über 10 Minuten (25.12.2026).
     */
    private void whenStable(CompletableFuture<AmazonPage> result, String previous, int attempt) {
        whenStable(engine, result, previous, attempt);
    }

    private void whenStable(WebEngine webEngine, CompletableFuture<AmazonPage> result, String previous, int attempt) {
        PauseTransition settle = new PauseTransition(SETTLE);
        settle.setOnFinished(e -> {
            try {
                String current = text(webEngine);
                if ((!current.isBlank() && current.equals(previous)) || attempt >= SETTLE_MAX) {
                    result.complete(page(webEngine));
                } else {
                    whenStable(webEngine, result, current, attempt + 1);
                }
            } catch (RuntimeException ex) {
                result.completeExceptionally(ex);
            }
        });
        settle.play();
    }

    private boolean onTarget(String targetPath) {
        String location = engine.getLocation();
        return location != null && URI.create(location).getPath().startsWith(targetPath);
    }

    private AmazonPage page(WebEngine webEngine) {
        String location = webEngine.getLocation();
        Object structure = probe.isEnabled() ? webEngine.executeScript(STRUCTURE_SCRIPT) : "";
        return new AmazonPage(location == null ? null : URI.create(location), webEngine.getTitle(), text(webEngine),
                structure == null ? "" : structure.toString());
    }

    /**
     * Lädt die Seiten gleichzeitig in Hintergrund-Browsern ({@link WebEngine} ohne Fenster, je Seite einer). Sie teilen
     * sich die Anmeldung mit dem Fenster, weil die WebView ihre Cookies im Speicher des Programms hält.
     */
    @Override
    public List<AmazonPage> openAll(List<URI> urls) {
        List<CompletableFuture<AmazonPage>> loaded = new ArrayList<>();
        urls.forEach(url -> loaded.add(new CompletableFuture<>()));
        Platform.runLater(() -> {
            for (int i = 0; i < urls.size(); i++) {
                CompletableFuture<AmazonPage> result = loaded.get(i);
                try {
                    while (background.size() <= i) {
                        background.add(new WebEngine());
                    }
                    WebEngine webEngine = background.get(i);
                    whenLoaded(webEngine, result);
                    webEngine.load(urls.get(i).toString());
                } catch (RuntimeException e) {
                    result.completeExceptionally(e);
                }
            }
        });
        List<AmazonPage> pages = new ArrayList<>();
        for (CompletableFuture<AmazonPage> page : loaded) {
            pages.add(await(page, true));
        }
        return pages;
    }

    /** Wie {@link #whenLoaded(CompletableFuture, String)} für einen Hintergrund-Browser, ohne Zielpfad. */
    private void whenLoaded(WebEngine webEngine, CompletableFuture<AmazonPage> result) {
        ChangeListener<Worker.State> listener = new ChangeListener<>() {
            @Override
            public void changed(javafx.beans.value.ObservableValue<? extends Worker.State> o, Worker.State old,
                                Worker.State state) {
                if (state == Worker.State.FAILED || state == Worker.State.CANCELLED) {
                    webEngine.getLoadWorker().stateProperty().removeListener(this);
                    result.completeExceptionally(new IllegalStateException("Die Amazon-Seite ließ sich nicht laden."));
                } else if (state == Worker.State.SUCCEEDED) {
                    webEngine.getLoadWorker().stateProperty().removeListener(this);
                    whenStable(webEngine, result, "", 0);
                }
            }
        };
        webEngine.getLoadWorker().stateProperty().addListener(listener);
    }

    private void ensureStage() {
        if (stage != null) {
            return;
        }
        WebView view = new WebView();
        engine = view.getEngine();

        title = new Label();
        title.getStyleClass().add("dialog-title");
        hint = new Label();
        hint.getStyleClass().add("muted-small");
        hint.setWrapText(true);
        HBox.setHgrow(hint, Priority.ALWAYS);
        HBox header = new HBox(new FontIcon("fab-amazon"), new javafx.scene.layout.VBox(4, title, hint));
        header.getStyleClass().add("dialog-header");

        Button cancel = new Button("Abbrechen", new FontIcon("fas-times"));
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> {
            cancelled = true;
            if (stage.getOnCloseRequest() != null) {
                stage.getOnCloseRequest().handle(null);
            }
            stage.hide();
        });
        HBox buttons = new HBox(cancel);
        buttons.getStyleClass().add("dialog-buttons");

        BorderPane root = new BorderPane(view, header, null, buttons, null);
        Scene scene = new Scene(root, 1000, 760);
        scene.getStylesheets().add(getClass().getResource("/css/bankdesk.css").toExternalForm());
        stage = new Stage();
        AppIcons.apply(stage);
        stage.setScene(scene);
        stage.setOnHidden(e -> stage.setOnCloseRequest(null));
    }

    private void showLogin() {
        stage.setTitle("Amazon – Anmeldung");
        title.setText("Bei Amazon anmelden");
        hint.setText("Bitte melde dich hier selbst bei Amazon an. BankDesk liest danach nur deine Zahlungen und "
                + "Bestellungen; Passwort und Anmeldung werden nicht gespeichert.");
    }

    /**
     * Zeigt das Fenster beim Nachladen: Amazon lädt weitere Einträge erst, wenn das Ende der Liste sichtbar ist, und
     * das gelingt nur in einem angezeigten Fenster.
     */
    private void showReading() {
        stage.setTitle("Amazon – Zahlungen werden gelesen");
        title.setText("Zahlungen werden gelesen …");
        hint.setText("BankDesk scrollt durch deine Amazon-Zahlungen. Das Fenster schließt sich danach von selbst; "
                + "„Abbrechen“ beendet den Abruf.");
        if (!stage.isShowing()) {
            cancelled = false;
            stage.setOnCloseRequest(e -> cancelled = true);
            stage.show();
        }
    }

    @Override
    public Optional<AmazonPage> loadMore() {
        CompletableFuture<Optional<AmazonPage>> grown = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                ensureStage();
                showReading();
                String before = text();
                engine.executeScript(SCROLL_SCRIPT);
                waitForChange(before, grown, 0, 30, () -> engine.executeScript(SCROLL_SCRIPT));
            } catch (RuntimeException e) {
                grown.completeExceptionally(e);
            }
        });
        Optional<AmazonPage> page = awaitOptional(grown);
        if (cancelled) {
            throw new UserCancelledException();
        }
        return page;
    }

    @Override
    public List<String> selectOptions(String id) {
        CompletableFuture<List<String>> values = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                Object result = engine == null ? null : engine.executeScript(
                        "(function(id){var s=document.getElementById(id);if(!s||!s.options)return '';"
                                + "var v=[];for(var i=0;i<s.options.length;i++)v.push(s.options[i].value);"
                                + "return v.join('\\n');})('" + id.replace("'", "") + "')");
                String text = result == null ? "" : result.toString();
                values.complete(text.isBlank() ? List.of() : List.of(text.split("\n")));
            } catch (RuntimeException e) {
                values.completeExceptionally(e);
            }
        });
        try {
            return values.get(LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abruf wurde unterbrochen.", e);
        } catch (ExecutionException | TimeoutException e) {
            log.info("Amazon: Zeitraum-Auswahl nicht lesbar ({}).", e.getClass().getSimpleName());
            return List.of();
        }
    }

    @Override
    public void finish() {
        Platform.runLater(() -> {
            if (stage != null && stage.isShowing()) {
                stage.hide();
            }
        });
    }

    /** Ans Ende der Seite und das letzte Element der Liste ins Bild, damit die Seite nachlädt. */
    private static final String SCROLL_SCRIPT = """
            (function(){window.scrollTo(0,document.body.scrollHeight);
            var a=document.querySelectorAll('#__next a');if(a.length)a[a.length-1].scrollIntoView(false);
            window.dispatchEvent(new Event('scroll'));return 'ok';})()""";

    private static AmazonPage await(CompletableFuture<AmazonPage> future, boolean withTimeout) {
        try {
            return withTimeout ? future.get(LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS) : future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abruf wurde unterbrochen.", e);
        } catch (TimeoutException e) {
            throw new IllegalStateException("Amazon antwortet nicht (Zeitüberschreitung).", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Die Amazon-Seite ließ sich nicht laden.", e.getCause());
        }
    }
}
