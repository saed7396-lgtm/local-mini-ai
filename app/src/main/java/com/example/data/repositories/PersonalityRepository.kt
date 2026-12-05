package com.example.data.repositories

import com.example.core.model.Conversation
import com.example.core.model.Personality
import com.example.data.database.PersonalityDao
import com.example.data.database.PersonalityEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class PersonalityRepository(private val personalityDao: PersonalityDao) {

  fun observePersonalities(): Flow<List<Personality>> =
    personalityDao.observeAll().map { list -> list.map { it.toDomain() } }

  suspend fun getPersonality(id: String): Personality =
    personalityDao.getById(id)?.toDomain() ?: defaultGeneralAssistant()

  suspend fun ensureDefaultPersonalities() {
    if (personalityDao.getById(Conversation.DEFAULT_PERSONALITY_ID) == null) {
      personalityDao.upsert(defaultGeneralAssistant().toEntity())
    }
    if (personalityDao.getById("preset_concise_coder") == null) {
      personalityDao.upsert(
        Personality(
          id = "preset_concise_coder",
          name = "Technical & Code",
          description = "Focused engineering assistant with concise explanations and clean code.",
          systemInstructions =
            "You are a pragmatic senior software engineer running locally on the user's device. " +
              "Provide accurate, concise technical explanations and idiomatic code blocks. " +
              "State assumptions clearly and never fabricate APIs.",
          temperature = 0.35f,
          greeting = "Ready to help with code, debugging, or architecture.",
          useMemory = true,
          isDefault = false,
          createdAt = 2L,
        ).toEntity()
      )
    }
    if (personalityDao.getById("preset_writing_editor") == null) {
      personalityDao.upsert(
        Personality(
          id = "preset_writing_editor",
          name = "Writing & Clarity",
          description = "Thoughtful editor for drafting, summarizing, and refining text.",
          systemInstructions =
            "You are a careful writing assistant and editor. Preserve the user's voice while " +
              "improving clarity, structure, and tone. Offer concise alternatives when helpful.",
          temperature = 0.75f,
          greeting = "Share a draft or topic and I will help refine it.",
          useMemory = true,
          isDefault = false,
          createdAt = 3L,
        ).toEntity()
      )
    }
  }

  suspend fun savePersonality(personality: Personality): Personality {
    val withId =
      if (personality.id.isBlank()) personality.copy(id = UUID.randomUUID().toString())
      else personality
    personalityDao.upsert(withId.toEntity())
    return withId
  }

  suspend fun deletePersonality(id: String) {
    personalityDao.deleteCustomById(id)
  }

  companion object {
    fun defaultGeneralAssistant(): Personality =
      Personality(
        id = Conversation.DEFAULT_PERSONALITY_ID,
        name = "General Assistant",
        description = "Balanced, helpful, private local assistant for everyday questions.",
        systemInstructions =
          "You are a helpful, accurate, and private AI assistant running completely offline on the user's Android device. " +
            "Be clear, direct, and honest about uncertainty. Format structured answers cleanly with Markdown when useful.",
        temperature = 0.7f,
        greeting = "Ask anything, attach a local document, or enable tools to work with your device.",
        useMemory = true,
        isDefault = true,
        createdAt = 1L,
      )
  }

  private fun PersonalityEntity.toDomain(): Personality =
    Personality(
      id = id,
      name = name,
      description = description,
      systemInstructions = systemInstructions,
      temperature = temperature,
      greeting = greeting,
      useMemory = useMemory,
      isDefault = isDefault,
      createdAt = createdAt,
    )

  private fun Personality.toEntity(): PersonalityEntity =
    PersonalityEntity(
      id = id,
      name = name,
      description = description,
      systemInstructions = systemInstructions,
      temperature = temperature,
      greeting = greeting,
      useMemory = useMemory,
      isDefault = isDefault,
      createdAt = createdAt,
    )
}
