package io.github.yuvrajtiwary.earlybird.telegram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.yuvrajtiwary.earlybird.persistence.User;
import io.github.yuvrajtiwary.earlybird.profiles.ProfileService;
import io.github.yuvrajtiwary.earlybird.profiles.ResumeAnalyzer;
import io.github.yuvrajtiwary.earlybird.telegram.Session.Draft;
import io.github.yuvrajtiwary.earlybird.telegram.Session.State;
import io.github.yuvrajtiwary.earlybird.telegram.api.Chat;
import io.github.yuvrajtiwary.earlybird.telegram.api.Document;
import io.github.yuvrajtiwary.earlybird.telegram.api.Message;
import io.github.yuvrajtiwary.earlybird.telegram.api.TelegramApi;
import io.github.yuvrajtiwary.earlybird.telegram.api.TelegramException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Semaphore;
import org.junit.jupiter.api.Test;

/** Issue #56: resumes are read one at a time, so a burst of uploads can't exhaust a 512 MB instance. */
class ResumeUploadTest {

    private static final long CHAT = 77L;
    private final TelegramApi api = mock(TelegramApi.class);
    private final SessionStore sessions = mock(SessionStore.class);
    private final ResumeAnalyzer analyzer = mock(ResumeAnalyzer.class);
    private final User user = new User(5, 77, CHAT, "Asha", null, User.Status.ONBOARDING, null, Instant.EPOCH, null);
    private final Message pdf = new Message(10, null, new Chat(CHAT, "private"), 1L, null,
            new Document("F1", "U1", "resume.pdf", "application/pdf", 2048L));

    private ResumeUpload upload(Semaphore gate) {
        when(sessions.load(5)).thenReturn(new Session(State.ONBOARDING_RESUME, Draft.empty()));
        return new ResumeUpload(api, sessions, mock(ProfileService.class), analyzer, mock(ProfileFlows.class),
                new Cards("https://eb.test"), gate, Duration.ofMillis(20));
    }

    @Test
    void aResumeArrivingWhileAnotherIsReadIsAskedToComeBack() throws Exception {
        upload(new Semaphore(0)).onDocument(user, pdf); // another resume holds the only turn

        verify(api).sendMessage(CHAT, Texts.resumeBusy(), null);
        verify(api, never()).getFile(anyString());
        verify(analyzer, never()).analyze(any());
    }

    @Test
    void theTurnIsGivenBackEvenWhenReadingFails() throws Exception {
        Semaphore gate = new Semaphore(1);
        when(api.sendMessage(eq(CHAT), anyString(), isNull())).thenReturn(pdf);
        when(api.getFile("F1")).thenThrow(new TelegramException(400, "file is gone", null));

        upload(gate).onDocument(user, pdf);

        verify(api).editMessageText(eq(CHAT), anyLong(), eq("I couldn't download that file from Telegram. Please send it again."),
                isNull(), isNull());
        assertThat(gate.availablePermits()).isEqualTo(1);
    }
}
