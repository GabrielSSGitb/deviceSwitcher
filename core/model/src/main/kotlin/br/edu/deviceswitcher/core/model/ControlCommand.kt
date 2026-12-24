package br.edu.deviceswitcher.core.model

/**
 * Comando emitido pelo celular em direcao a um dispositivo.
 *
 * @param capability acao pretendida.
 * @param graceSeconds atraso solicitado ao destino antes de executar (quando suportado),
 *   dando ao usuario do outro lado a chance de cancelar. Ignorado por protocolos que nao
 *   tem esse conceito (Roku, webOS, Wake-on-LAN).
 * @param force pula a confirmacao de sessao aberta no destino, quando o protocolo permite.
 */
data class ControlCommand(
    val capability: ControlCapability,
    val graceSeconds: Int = 0,
    val force: Boolean = false,
)
