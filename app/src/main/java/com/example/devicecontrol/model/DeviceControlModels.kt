package com.example.devicecontrol.model

import com.example.core.model.ToolRiskLevel
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

enum class DeviceControlRiskLevel(
  val level: Int,
  val label: String,
  val description: String,
) {
  LEVEL_0_READ_ONLY(
    level = 0,
    label = "Level 0: Read Only",
    description = "Device inspection, diagnostics, and read-only reporting.",
  ),
  LEVEL_1_SAFE(
    level = 1,
    label = "Level 1: Safe",
    description = "Opening Android settings screens or harmless non-destructive lookups.",
  ),
  LEVEL_2_REVERSIBLE(
    level = 2,
    label = "Level 2: Reversible",
    description = "Modifies reversible battery, display, audio, or app settings with rollback.",
  ),
  LEVEL_3_DESTRUCTIVE_OR_SENSITIVE(
    level = 3,
    label = "Level 3: Sensitive / Destructive",
    description = "Requires explicit user confirmation before deleting data, uninstalling, or changing sensitive access.",
  ),
  LEVEL_4_PROHIBITED(
    level = 4,
    label = "Level 4: Prohibited",
    description = "Root exploits, bootloader unlock, security bypass, or privileged abuse — strictly blocked.",
  );

  fun toToolRiskLevel(): ToolRiskLevel =
    when (this) {
      LEVEL_0_READ_ONLY,
      LEVEL_1_SAFE -> ToolRiskLevel.LOW
      LEVEL_2_REVERSIBLE -> ToolRiskLevel.MEDIUM
      LEVEL_3_DESTRUCTIVE_OR_SENSITIVE,
      LEVEL_4_PROHIBITED -> ToolRiskLevel.HIGH
    }

  companion object {
    fun fromInt(value: Int): DeviceControlRiskLevel =
      entries.firstOrNull { it.level == value }
        ?: if (value >= 4) LEVEL_4_PROHIBITED else LEVEL_3_DESTRUCTIVE_OR_SENSITIVE
  }
}

enum class DeviceControlDomain(val label: String) {
  PERFORMANCE("Performance & Optimization"),
  BATTERY("Battery Management"),
  STORAGE("Storage & Cleanup"),
  APPS("Application Management"),
  NOTIFICATIONS("Notifications & Interruptions"),
  NETWORK("Network & Connectivity"),
  DISPLAY("Display & Interface"),
  AUDIO("Sound & Vibration"),
  PRIVACY_SECURITY("Privacy & Security"),
  SYSTEM_DIAGNOSTICS("System Diagnostics"),
  BACKGROUND_OPS("Background Operations"),
  XIAOMI_OEM("Xiaomi / Redmi / POCO"),
  ROLLBACK("Operation History & Rollback"),
  GENERAL("Dynamic Device Control"),
}

@Serializable
data class PlannedDeviceOperation(
  val stepOrder: Int = 1,
  val tool: String,
  val action: String = "read",
  val parameters: JsonObject = JsonObject(emptyMap()),
  val description: String = "",
  val verification: String = "tool_succeeded",
  val rollbackTool: String = "",
  val rollbackParameters: JsonObject = JsonObject(emptyMap()),
  val isOptional: Boolean = false,
)

@Serializable
data class DeviceControlPlan(
  val planId: String,
  val sessionId: String,
  val originalRequest: String,
  val intent: String,
  val intentSummary: String,
  val domain: DeviceControlDomain = DeviceControlDomain.GENERAL,
  val riskLevel: Int = 0,
  val requiresConfirmation: Boolean = false,
  val protectedApps: List<String> = emptyList(),
  val excludedCategories: List<String> = emptyList(),
  val requiredPermissions: List<String> = emptyList(),
  val requiredDeviceInfo: List<String> = emptyList(),
  val requiredTools: List<String> = emptyList(),
  val operations: List<PlannedDeviceOperation> = emptyList(),
  val expectedResult: String = "",
  val verificationProcedure: String = "",
  val rollbackAvailable: Boolean = false,
  val rollbackProcedure: String = "",
  val reportToUser: Boolean = true,
  val generatedByModel: Boolean = false,
  val fromLearnedTemplate: Boolean = false,
  val blockedReason: String? = null,
) {
  val riskClassification: DeviceControlRiskLevel
    get() = DeviceControlRiskLevel.fromInt(riskLevel)
}

@Serializable
data class DeviceControlStepOutcome(
  val operationId: String,
  val stepOrder: Int,
  val toolName: String,
  val action: String,
  val success: Boolean,
  val blockedBySafety: Boolean = false,
  val outputSummary: String,
  val previousValueJson: String = "",
  val newValueJson: String = "",
  val verified: Boolean = false,
  val verificationDetails: String = "",
  val rollbackAvailable: Boolean = false,
)

@Serializable
data class DeviceControlExecutionReport(
  val sessionId: String,
  val planId: String,
  val intent: String,
  val originalRequest: String,
  val overallSuccess: Boolean,
  val summary: String,
  val stepOutcomes: List<DeviceControlStepOutcome> = emptyList(),
  val reversibleOperationsCount: Int = 0,
  val verifiedCount: Int = 0,
  val executedAt: Long = System.currentTimeMillis(),
)

data class DeviceOperationHistoryItem(
  val id: String,
  val sessionId: String,
  val timestamp: Long,
  val userRequest: String,
  val intent: String,
  val toolName: String,
  val actionType: String,
  val parametersJson: String,
  val previousValueJson: String,
  val newValueJson: String,
  val riskLevel: Int,
  val executionSuccess: Boolean,
  val executionSummary: String,
  val verificationResult: String,
  val verified: Boolean,
  val rollbackAvailable: Boolean,
  val rollbackToolName: String,
  val rollbackParametersJson: String,
  val rolledBack: Boolean,
  val rolledBackAt: Long?,
)

data class LearnedPlanTemplate(
  val id: String,
  val normalizedIntent: String,
  val examplePhrases: String,
  val domain: DeviceControlDomain,
  val planJson: String,
  val successCount: Int,
  val createdAt: Long,
  val lastUsedAt: Long,
)
