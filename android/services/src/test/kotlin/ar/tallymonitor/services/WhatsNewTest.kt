package ar.tallymonitor.services

import ar.tallymonitor.services.WhatsNewPlan.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class WhatsNewTest {
    @Test fun primeraInstalacionSoloGuarda() {
        assertEquals(WhatsNewPlan(Action.SAVE_ONLY, "1.0.0"), WhatsNew.plan("", "1.0.0"))
        assertEquals(WhatsNewPlan(Action.SAVE_ONLY, "1.0.0"), WhatsNew.plan("", "1.0.0-debug"))
    }

    @Test fun igualNoMuestraNada() {
        assertEquals(Action.NONE, WhatsNew.plan("1.0.0", "1.0.0").action)
        assertEquals(Action.NONE, WhatsNew.plan("1.0.0", "1.0.0-debug").action)
    }

    @Test fun distintaMuestraLasNovedadesDeLaInstalada() {
        assertEquals(WhatsNewPlan(Action.SHOW, "1.0.1"), WhatsNew.plan("1.0.0", "1.0.1"))
        assertEquals(WhatsNewPlan(Action.SHOW, "1.0.0"), WhatsNew.plan("1.1.0", "1.0.0"))
    }

    @Test fun versionInstaladaIlegibleNoHaceNada() {
        assertEquals(Action.NONE, WhatsNew.plan("1.0.0", "").action)
        assertEquals(Action.NONE, WhatsNew.plan("", null).action)
        assertEquals(Action.NONE, WhatsNew.plan("1.0.0", "x.y").action)
    }
}
