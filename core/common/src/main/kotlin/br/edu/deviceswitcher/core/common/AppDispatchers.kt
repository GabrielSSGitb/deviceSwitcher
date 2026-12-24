package br.edu.deviceswitcher.core.common

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * Dispatchers injetados em vez de usados direto de [Dispatchers].
 *
 * Isso existe para o teste: trocando esta instancia por uma baseada em
 * `UnconfinedTestDispatcher`, qualquer repositorio ou caso de uso roda de forma
 * deterministica sem `Thread.sleep`.
 */
data class AppDispatchers(
    val main: CoroutineDispatcher = Dispatchers.Main,
    val default: CoroutineDispatcher = Dispatchers.Default,
    /**
     * Varredura de rede abre dezenas de sockets bloqueantes ao mesmo tempo.
     * [Dispatchers.IO] cresce sob demanda, ao contrario de [Dispatchers.Default],
     * que e limitado ao numero de nucleos e seria estrangulado por I/O bloqueante.
     */
    val io: CoroutineDispatcher = Dispatchers.IO,
)
