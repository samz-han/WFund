package com.example.data.remote

data class MigrationGateDecision(
    val isApproved: Boolean,
    val reason: String,
    val approvedByEmail: String? = null,
    val approvalSource: String? = null,
    val reconciledAtMillis: Long = 0L
)

/**
 * Server-backed fail-closed safety gate preventing automatic seeding or cloud writes
 * against an unverified or newly created Firestore backend.
 */
object MigrationSafetyGate {

    fun evaluateServerState(
        state: MigrationStateFs?,
        expectedSuperAdminEmail: String = FirestoreConstants.SUPER_ADMIN_EMAIL
    ): MigrationGateDecision {
        val targetAdmin = expectedSuperAdminEmail.trim().lowercase()
        if (state == null) {
            return MigrationGateDecision(
                isApproved = false,
                reason = "Cloud sync paused: migration verification not yet recorded on server. Local data remains safe."
            )
        }
        if (!state.migrationApproved) {
            return MigrationGateDecision(
                isApproved = false,
                reason = "Cloud sync paused: migration approval is false on server."
            )
        }
        val approvedBy = state.approvedByEmail.trim().lowercase()
        if (approvedBy != targetAdmin) {
            return MigrationGateDecision(
                isApproved = false,
                reason = "Cloud sync paused: approval must come from Super Admin ($targetAdmin)."
            )
        }
        val stateTarget = state.expectedSuperAdminEmail.trim().lowercase()
        if (stateTarget != targetAdmin) {
            return MigrationGateDecision(
                isApproved = false,
                reason = "Cloud sync paused: server Super Admin target does not match $targetAdmin."
            )
        }
        if (state.schemaVersion < FirestoreConstants.MIGRATION_SCHEMA_VERSION) {
            return MigrationGateDecision(
                isApproved = false,
                reason = "Cloud sync paused: migration schema version (${state.schemaVersion}) requires verification."
            )
        }
        return MigrationGateDecision(
            isApproved = true,
            reason = "Migration verified by $approvedBy",
            approvedByEmail = approvedBy,
            approvalSource = state.approvalSource,
            reconciledAtMillis = state.reconciledAtMillis
        )
    }
}
