package com.example.techcalc.cam.core

import java.io.File

/**
 * Файловое хранилище репозитория осевого инструмента.
 *
 * Отделено от репозитория, чтобы последний оставался чистым (JSON-логика),
 * а работа с файлами была тестируемой через временный каталог.
 */
object CuttingToolsFile {

    fun load(file: File): CuttingToolRepository =
        if (file.exists()) {
            runCatching { CuttingToolRepository.fromJson(file.readText()) }
                .getOrDefault(CuttingToolRepository())
        } else {
            CuttingToolRepository()
        }

    fun save(file: File, repo: CuttingToolRepository) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(repo.toJson())
        if (file.exists()) file.delete()
        tmp.renameTo(file)
    }
}
