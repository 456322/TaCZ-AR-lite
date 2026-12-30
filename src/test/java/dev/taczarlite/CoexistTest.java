package dev.taczarlite;

import org.junit.Test;
import static dev.taczarlite.ShaderPacks.Pass.*;
import static org.junit.Assert.*;

public class CoexistTest {
    @Test public void sameSessionSwitchesBothWays() {
        for (var pass : new ShaderPacks.Pass[]{PLAIN, PACK, SHADOW, PACK, PLAIN}) {
            assertEquals(pass != PLAIN, ShaderPacks.allowAr(true, pass));
            assertFalse(ShaderPacks.allowLitePack(pass, true));
        }
    }

    @Test public void noShaderOrUnknownPassLeavesArAvailable() {
        for (var pass : ShaderPacks.Pass.values()) assertTrue(ShaderPacks.allowAr(false, pass));
        assertTrue(ShaderPacks.allowAr(true, UNKNOWN));
    }

    @Test public void standalonePackRemainsAvailableOnlyInMainPass() {
        for (var pass : ShaderPacks.Pass.values())
            assertEquals(pass == PACK, ShaderPacks.allowLitePack(pass, false));
    }
}
