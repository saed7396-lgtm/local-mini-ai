package com.example.data.database

import androidx.room.TypeConverter
import com.example.core.model.MemoryCategory
import com.example.core.model.MessageRole
import com.example.core.model.ModelCompatibilityStatus
import com.example.core.model.ToolRiskLevel

class RoomConverters {
  @TypeConverter fun fromRole(role: MessageRole): String = role.name
  @TypeConverter fun toRole(value: String): MessageRole = MessageRole.valueOf(value)

  @TypeConverter fun fromCategory(category: MemoryCategory): String = category.name
  @TypeConverter fun toCategory(value: String): MemoryCategory = MemoryCategory.valueOf(value)

  @TypeConverter fun fromCompat(status: ModelCompatibilityStatus): String = status.name
  @TypeConverter
  fun toCompat(value: String): ModelCompatibilityStatus = ModelCompatibilityStatus.valueOf(value)

  @TypeConverter fun fromRisk(risk: ToolRiskLevel): String = risk.name
  @TypeConverter fun toRisk(value: String): ToolRiskLevel = ToolRiskLevel.valueOf(value)
}
