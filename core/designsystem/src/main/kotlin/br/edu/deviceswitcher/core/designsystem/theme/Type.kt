package br.edu.deviceswitcher.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Tipografia padrao do Material 3 com um acrescimo: [MonoLabel], usado para IP, MAC e
 * numero de porta. Fonte monoespacada alinha os digitos em coluna e evita a confusao
 * classica entre 0/O e 1/l em enderecos.
 */
val DeviceSwitcherTypography = Typography()

val MonoLabel = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Normal,
    fontSize = 13.sp,
    letterSpacing = 0.sp,
)
