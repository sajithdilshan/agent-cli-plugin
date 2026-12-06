package org.sajith.agentcli.plugin.toolwindow.review

import com.intellij.ui.JBColor
import com.intellij.ui.scale.JBUIScale
import com.intellij.util.ui.JBFont
import java.awt.Color
import java.awt.Component
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import javax.swing.Icon

/** [base] with a small count pill in its top-right corner, e.g. the number of pending comments. */
class CountBadgeIcon(
    private val base: Icon,
    count: Int,
) : Icon {
    private val label = if (count > MAX_SHOWN) "$MAX_SHOWN+" else count.toString()

    override fun paintIcon(
        c: Component?,
        g: Graphics,
        x: Int,
        y: Int,
    ) {
        base.paintIcon(c, g, x, y)
        val g2 = g.create() as Graphics2D
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g2.font = JBFont.small().deriveFont(JBUIScale.scale(8f)).asBold()
            val metrics = g2.fontMetrics
            val height = JBUIScale.scale(9)
            val width = maxOf(height, metrics.stringWidth(label) + JBUIScale.scale(4))
            val badgeX = x + iconWidth - width + JBUIScale.scale(2)
            val badgeY = y - JBUIScale.scale(2)
            g2.color = BADGE
            g2.fillRoundRect(badgeX, badgeY, width, height, height, height)
            g2.color = Color.WHITE
            val textX = badgeX + (width - metrics.stringWidth(label)) / 2
            val textY = badgeY + (height - metrics.height) / 2 + metrics.ascent
            g2.drawString(label, textX, textY)
        } finally {
            g2.dispose()
        }
    }

    override fun getIconWidth(): Int = base.iconWidth

    override fun getIconHeight(): Int = base.iconHeight

    private companion object {
        const val MAX_SHOWN = 99
        val BADGE = JBColor(0x3574F0, 0x548AF7)
    }
}
