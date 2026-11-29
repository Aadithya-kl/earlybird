package io.github.yuvrajtiwary.earlybird.telegram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.yuvrajtiwary.earlybird.telegram.api.TelegramApi;
import io.github.yuvrajtiwary.earlybird.telegram.api.TelegramException;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** Issue #41: what people see before they press Start. */
class BotProfileTest {

    private final TelegramApi api = mock(TelegramApi.class);

    @Test
    void theDescriptionsFitTelegramsLimitsAndArePlainText() {
        assertThat(Texts.botShortDescription())
                .hasSizeLessThanOrEqualTo(BotProfile.MAX_SHORT_DESCRIPTION)
                .doesNotContain("<", "\n");
        assertThat(Texts.botDescription())
                .hasSizeLessThanOrEqualTo(BotProfile.MAX_DESCRIPTION)
                .doesNotContain("<", "  ") // no HTML, and the text block's line joins leave no double spaces
                .contains("hundreds of tech companies", "8 PM digest", "Tap Start");
    }

    @Test
    void publishesTheMenuAndOnlyTheDescriptionsThatChanged() {
        when(api.getMyShortDescription()).thenReturn(Texts.botShortDescription());
        when(api.getMyDescription()).thenReturn("");

        BotProfile.publish(api);

        verify(api).setMyCommands(Commands.MENU);
        verify(api, never()).setMyShortDescription(anyString());
        verify(api).setMyDescription(Texts.botDescription());
    }

    @Test
    void aTelegramErrorIsLoggedNotThrown() {
        doThrow(new TelegramException(429, "Too Many Requests: retry after 5", Duration.ofSeconds(5)))
                .when(api).setMyCommands(any());

        assertThatCode(() -> BotProfile.publish(api)).doesNotThrowAnyException();
        verify(api, never()).setMyDescription(anyString());
    }
}
