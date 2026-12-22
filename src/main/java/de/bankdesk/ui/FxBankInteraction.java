package de.bankdesk.ui;

import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.PayeeCheck;
import de.bankdesk.bank.TanContext;
import de.bankdesk.bank.psd2.AuthorizationWait;
import de.bankdesk.service.BankDirectory;
import de.bankdesk.service.BankDirectoryEntry;
import javafx.application.Platform;
import javafx.stage.Window;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import java.net.URI;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

/**
 * Zeigt die Rückfragen der Bank als Dialoge an. Die Bankanbindung ruft von einem
 * Arbeits-Thread aus auf und wartet; die Dialoge laufen im JavaFX-Thread.
 */
@Slf4j
@Component
public class FxBankInteraction implements BankInteraction {

    private final DialogService dialogs;
    private final ObjectProvider<BrowserOpener> browser;
    private final BankDirectory bankDirectory;

    public FxBankInteraction(DialogService dialogs, ObjectProvider<BrowserOpener> browser,
                             BankDirectory bankDirectory) {
        this.dialogs = dialogs;
        this.browser = browser;
        this.bankDirectory = bankDirectory;
    }

    /** Zugang und Bank für die Überschrift der Dialoge; den Banknamen liefert die Bankliste zur BLZ. */
    private TanTarget target(TanContext context) {
        TanContext known = context == null ? TanContext.NONE : context;
        String bankName = known.bankCode() == null ? null
                : bankDirectory.findByBankCode(known.bankCode()).map(BankDirectoryEntry::name).orElse(null);
        return TanTarget.of(known, bankName);
    }

    @Override
    public boolean awaitBrowserAuthorization(URI authorizationUrl, AuthorizationWait wait, boolean automaticReturn) {
        return onFxThread(() -> {
            boolean opened = openBrowser(authorizationUrl);
            return dialogs.awaitBrowserAuthorization(owner(), authorizationUrl, opened, automaticReturn, wait,
                    () -> openBrowser(authorizationUrl));
        });
    }

    /**
     * Öffnet die Adresse im Browser. {@code false}, wenn das sichtbar scheiterte; ein stilles Scheitern (kein
     * Browser eingerichtet) erkennt JavaFX nicht, deshalb zeigt der Dialog die Adresse immer an.
     */
    private boolean openBrowser(URI uri) {
        BrowserOpener opener = browser.getIfAvailable();
        if (opener == null) {
            log.warn("Browser kann nicht geöffnet werden (keine HostServices).");
            return false;
        }
        try {
            opener.open(uri);
            return true;
        } catch (RuntimeException e) {
            // Ohne Adresse: sie enthält Angaben zur Freigabe.
            log.warn("Browser ließ sich nicht öffnen ({}).", e.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public Optional<Choice> choose(TanContext context, String title, String message, List<Choice> options) {
        TanTarget target = target(context);
        return onFxThread(() -> dialogs.choose(owner(), target, title, message, options));
    }

    @Override
    public Optional<String> askTan(TanContext context, String challenge) {
        TanTarget target = target(context);
        return onFxThread(() -> dialogs.askTan(owner(), target, challenge));
    }

    @Override
    public Optional<String> askPhotoTan(TanContext context, String challenge, byte[] image) {
        TanTarget target = target(context);
        return onFxThread(() -> dialogs.askPhotoTan(owner(), target, challenge, image));
    }

    @Override
    public boolean confirmPayee(PayeeCheck check) {
        return onFxThread(() -> dialogs.confirmPayee(owner(), check));
    }

    @Override
    public boolean confirmDecoupled(TanContext context, String message) {
        TanTarget target = target(context);
        return onFxThread(() -> dialogs.confirmDecoupled(owner(), target, message));
    }

    /** Führt die Aktion im JavaFX-Thread aus und wartet auf das Ergebnis. */
    private static <T> T onFxThread(Supplier<T> action) {
        if (Platform.isFxApplicationThread()) {
            return action.get();
        }
        CompletableFuture<T> future = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                future.complete(action.get());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abfrage wurde unterbrochen.", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("Dialog konnte nicht angezeigt werden.", e.getCause());
        }
    }

    /** Das aktive Fenster, sonst irgendein sichtbares. */
    private static Window owner() {
        return Window.getWindows().stream()
                .filter(Window::isShowing)
                .filter(Window::isFocused)
                .findFirst()
                .or(() -> Window.getWindows().stream().filter(Window::isShowing).findFirst())
                .orElse(null);
    }
}
