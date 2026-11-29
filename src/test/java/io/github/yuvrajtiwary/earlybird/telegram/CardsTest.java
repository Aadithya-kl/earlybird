package io.github.yuvrajtiwary.earlybird.telegram;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.yuvrajtiwary.earlybird.telegram.Cards.Card;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/** Issue #20: every header card the bot asks for exists, at full size, and no card file is left unused. */
class CardsTest {

    @Test
    void everyCardHasAFullSizePng() {
        assertThat(Card.values()).allSatisfy(card -> {
            try (InputStream png = CardsTest.class.getResourceAsStream("/static/cards/" + card.file())) {
                assertThat(png).as("%s (run scripts/cards/OnboardingCards.java)", card.file()).isNotNull();
                BufferedImage image = ImageIO.read(png);
                assertThat(image.getWidth()).isEqualTo(1200);
                assertThat(image.getHeight()).isEqualTo(600);
            }
        });
    }

    @Test
    void everyPngIsACard() throws Exception {
        Resource[] pngs = new PathMatchingResourcePatternResolver().getResources("classpath:static/cards/*.png");

        assertThat(Arrays.stream(pngs).map(Resource::getFilename))
                .containsExactlyInAnyOrder(Arrays.stream(Card.values()).map(Card::file).toArray(String[]::new));
    }

    @Test
    void urlsPointAtThePublicSiteAndCarryTheVersion() {
        var cards = new Cards("https://eb.example/");

        assertThat(cards.url(Card.WELCOME)).isEqualTo("https://eb.example/cards/welcome.png?v=" + Cards.VERSION);
        assertThat(cards.url(Card.ROLES)).isEqualTo("https://eb.example/cards/step-1-roles.png?v=" + Cards.VERSION);
    }
}
