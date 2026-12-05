package dev.fonebrew.ui.components

import com.asystemofcells.hyle.cells.HyleProvenanceSource
import com.asystemofcells.hyle.cells.HyleProvenanceText
import dev.fonebrew.domain.provenance.ProvenanceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProvenanceMappingTest {
    @Test fun localAndCloudMapToHyleSources() {
        assertEquals(HyleProvenanceSource.ON_DEVICE, hyleSourceFor(ProvenanceState.LOCAL))
        assertEquals(HyleProvenanceSource.CLOUD, hyleSourceFor(ProvenanceState.CLOUD))
    }

    @Test fun mixedAndUnknownKeepTheirOwnGlyphAndLabel() {
        assertNull(hyleSourceFor(ProvenanceState.MIXED))
        assertNull(hyleSourceFor(ProvenanceState.UNKNOWN))
    }

    @Test fun spokenFormMatchesTheOldContentDescription() {
        // Before the swap TalkBack read "On-device" / "Cloud, watched"; it must not regress.
        for (s in listOf(ProvenanceState.LOCAL, ProvenanceState.CLOUD)) {
            val old = if (s.watched) "${s.label}, watched" else s.label
            assertEquals(old, HyleProvenanceText.spoken(hyleSourceFor(s)!!, null, s.watched))
        }
    }

    @Test fun networkMarkSpeaksWordAndWatchedFlagFromCaller() {
        assertEquals("Network, SSH, watched", HyleProvenanceText.spoken(HyleProvenanceSource.NETWORK, "SSH", true))
        assertEquals("Network, SSH", HyleProvenanceText.spoken(HyleProvenanceSource.NETWORK, "SSH", false))
    }
}
