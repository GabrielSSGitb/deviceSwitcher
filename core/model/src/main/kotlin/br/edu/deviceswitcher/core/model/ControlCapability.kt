package br.edu.deviceswitcher.core.model

/**
 * Acao que um dispositivo *comprovadamente* aceita.
 *
 * O app nunca oferece um botao sem uma capacidade correspondente: cada capacidade so
 * aparece depois que algum [br.edu.deviceswitcher.core.model.ControlEndpoint] foi
 * confirmado (porta aberta, agente pareado, handshake concluido).
 */
enum class ControlCapability(val label: String, val destructive: Boolean) {
    POWER_OFF("Desligar", destructive = true),
    REBOOT("Reiniciar", destructive = true),
    SLEEP("Suspender", destructive = false),
    LOCK("Bloquear sessao", destructive = false),
    WAKE_ON_LAN("Ligar (Wake-on-LAN)", destructive = false),
    VOLUME_UP("Aumentar volume", destructive = false),
    VOLUME_DOWN("Diminuir volume", destructive = false),
    MUTE("Mudo", destructive = false),
    MEDIA_PLAY_PAUSE("Play / Pause", destructive = false),
    STOP_CASTING("Parar transmissao", destructive = false),
}
