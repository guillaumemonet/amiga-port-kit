package fr.eloane.kit.data;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class PortConfigGpu2dTest {

    private static PortConfig read(String extra) throws Exception {
        String json = "{ \"game\": \"Demo\"" + extra + ", \"data\": { \"required\": false, \"format\": \"none\" } }";
        return PortConfig.load(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void laDeuxDSurGpuSeDeclareDansLaConfiguration() throws Exception {
        assertFalse(read("").gpu2d());
        assertTrue(read(", \"gpu2d\": true").gpu2d());
    }
}
