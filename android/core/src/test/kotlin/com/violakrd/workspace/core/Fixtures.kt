package com.violakrd.workspace.core

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File

internal object Fixtures {
    fun text(name: String): String = File(System.getProperty("fixtures"), "$name.json").readText()
    fun json(name: String): JsonObject = WorkspaceJson.parseToJsonElement(text(name)).jsonObject
    fun <T> read(name: String, type: DeserializationStrategy<T>): T = WorkspaceJson.decodeFromString(type, text(name))
    fun <T> props(name: String, type: DeserializationStrategy<T>): T =
        WorkspaceJson.decodeFromJsonElement(type, json(name).getValue("props"))
}

internal fun account(
    type: AccountType,
    vararg roles: String,
    permissions: List<String> = emptyList(),
): Account = Account(id = 7, name = "Rona Test", roles = roles.toList(), permissions = permissions, accountType = type)
