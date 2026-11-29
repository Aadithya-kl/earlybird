package io.github.yuvrajtiwary.earlybird.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class EnvExampleTest {
    private static final Pattern APPLICATION_VARIABLE = Pattern.compile("\\$\\{([A-Z][A-Z0-9_]*)(?::[^}]*)?}");
    private static final Pattern ENV_EXAMPLE_VARIABLE = Pattern.compile("(?m)^\\s*#?\\s*([A-Z][A-Z0-9_]*)\\s*=");
    private static final Set<String> SET_ELSEWHERE = Set.of("GIT_COMMIT");

    @Test
    void everyApplicationEnvironmentVariableIsDocumented() throws IOException {
        String applicationConfig = Files.readString(Path.of("src/main/resources/application.yml"));
        String envExample = Files.readString(Path.of(".env.example"));

        Set<String> configuredVariables = findNames(APPLICATION_VARIABLE, applicationConfig);
        configuredVariables.removeAll(SET_ELSEWHERE);
        Set<String> documentedVariables = findNames(ENV_EXAMPLE_VARIABLE, envExample);

        Set<String> undocumentedVariables = new HashSet<>(configuredVariables);
        undocumentedVariables.removeAll(documentedVariables);

        assertThat(undocumentedVariables)
                .as("environment variables in application.yml must be listed in .env.example")
                .isEmpty();
    }

    private static Set<String> findNames(Pattern pattern, String text) {
        Set<String> names = new HashSet<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }
}
