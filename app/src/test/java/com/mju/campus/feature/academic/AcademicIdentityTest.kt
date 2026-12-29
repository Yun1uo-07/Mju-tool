package com.mju.campus.feature.academic

import com.mju.campus.data.AcademicSessionPlan
import com.mju.campus.data.academicSessionPlan
import org.junit.Assert.*
import org.junit.Test

class AcademicIdentityTest {
    @Test fun firstAssociationLeavesImportedSemestersIntact() {
        assertEquals(AcademicSessionPlan("A", false, false), academicSessionPlan("", "A", false, false))
    }

    @Test fun missingStudentNumberWithUnconfirmedSessionCannotClearHistory() {
        assertThrows(IllegalStateException::class.java) { academicSessionPlan("A", " ", true, false) }
        assertThrows(IllegalStateException::class.java) { academicSessionPlan("", "", true, false) }
    }

    @Test fun unchangedSessionCanFillInMissingMetadata() {
        assertEquals(AcademicSessionPlan("A", false, true), academicSessionPlan("A", "", true, true))
        assertEquals(AcademicSessionPlan("A", false, false), academicSessionPlan("", " A ", true, true))
    }

    @Test fun newLoginWithSameStudentPreservesHistoryAndNewStudentDoesNot() {
        assertEquals(AcademicSessionPlan("A", false, true), academicSessionPlan(" A ", "A", true, false))
        assertEquals(AcademicSessionPlan("B", true, false), academicSessionPlan("A", "B", true, false))
        assertEquals(AcademicSessionPlan("B", true, false), academicSessionPlan("A", "B", true, true))
    }
}
