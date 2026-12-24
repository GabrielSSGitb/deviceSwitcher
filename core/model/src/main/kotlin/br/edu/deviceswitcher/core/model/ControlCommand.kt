package br.edu.deviceswitcher.core.model

data class ControlCommand(
    val capability: ControlCapability,
    val graceSeconds: Int = 0,
    val force: Boolean = false,
)
