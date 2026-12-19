package fr.eloane.kit.display.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class GpuInfoTest {

    @Test
    void recognisesSoftwareRendering() {
        assertTrue(new GpuInfo("Microsoft Corporation", "GDI Generic", "1.1.0", false).software());
        assertTrue(new GpuInfo("Mesa", "llvmpipe (LLVM 15.0.7, 256 bits)", "4.5 (Compatibility Profile) Mesa 23.0", true)
                .software());
        GpuInfo nvidia = new GpuInfo("NVIDIA Corporation", "NVIDIA GeForce RTX 3070 Laptop GPU/PCIe/SSE2",
                "4.6.0 NVIDIA 566.36", true);
        assertFalse(nvidia.software());
        assertEquals("NVIDIA GeForce RTX 3070 Laptop GPU/PCIe/SSE2, OpenGL 4.6.0", nvidia.summary());
    }
}
