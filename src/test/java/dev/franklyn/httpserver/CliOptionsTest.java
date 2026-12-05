package dev.franklyn.httpserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.franklyn.httpserver.server.Mode;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CliOptionsTest {
    @Test
    void acceptsBothOptionStyles() {
        CliOptions options = CliOptions.parse("--port=9000", "--mode", "nio", "--threads=4", "--root", "public");

        assertThat(options.config().port()).isEqualTo(9000);
        assertThat(options.mode()).isEqualTo(Mode.NIO);
        assertThat(options.config().threads()).isEqualTo(4);
        assertThat(options.root()).contains(Path.of("public"));
        assertThat(options.accessLog()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"--port=70000", "--port=x", "--threads=0", "--mode=fibers", "--nope=1",
            "--access-log=maybe", "--port"})
    void rejectsBadArguments(String argument) {
        assertThatThrownBy(() -> CliOptions.parse(argument)).isInstanceOf(IllegalArgumentException.class);
    }
}
