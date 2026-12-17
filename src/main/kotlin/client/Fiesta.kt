package client

import java.awt.Color
import java.awt.Dimension
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GraphicsEnvironment
import java.awt.RenderingHints
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.JPanel
import javax.swing.JWindow
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// Dibujo la despedida con las herramientas de Java que ya tenemos instaladas.
internal object Fiesta {
    private var ventana: JWindow? = null

    fun mostrar() {
        println("¡Turno de aplausos concedido! ¡Gracias por su atención!")
        if (GraphicsEnvironment.isHeadless()) return

        // Java se encarga de la animación aparte para que el teclado siga funcionando.
        SwingUtilities.invokeLater {
            if (ventana != null) return@invokeLater
            val dibujo = DronBailarin()
            val fiesta = JWindow()
            ventana = fiesta
            fiesta.focusableWindowState = false
            fiesta.contentPane = dibujo
            fiesta.pack()
            fiesta.setLocationRelativeTo(null)
            fiesta.isVisible = true

            val reloj = Timer(25, null)
            fun cerrar() {
                reloj.stop()
                fiesta.dispose()
                ventana = null
            }
            fiesta.addMouseListener(object : MouseAdapter() {
                override fun mousePressed(e: MouseEvent) = cerrar()
            })
            val inicio = System.nanoTime()
            reloj.addActionListener {
                dibujo.segundos = (System.nanoTime() - inicio) / 1_000_000_000.0
                if (dibujo.segundos >= 7) cerrar() else dibujo.repaint()
            }
            reloj.start()
        }
    }
}

private class DronBailarin : JPanel() {
    var segundos = 0.0
    private val menta = Color(0x60EBD1)
    private val colores = listOf(menta, Color(0xFFC164), Color(0xFF8994), Color(0x92CAFF))

    init {
        preferredSize = Dimension(800, 450)
        background = Color(0x081322)
    }

    override fun paintComponent(g: Graphics) {
        super.paintComponent(g)
        val pincel = g.create() as Graphics2D
        pincel.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)

        // Hago caer cada papel a su ritmo. Al llegar al borde vuelve a entrar por arriba.
        for (i in 0 until 95) {
            val x = (i * 137 % width) + (15 * sin(segundos * 3 + i)).toInt()
            val y = ((i * 97 + segundos * (60 + i % 80)) % (height + 20)).toInt() - 10
            if (y > 275 && x in 75..725) continue
            pincel.color = colores[i % colores.size]
            pincel.fillRoundRect(x, y, 5, 5 + i % 8, 3, 3)
        }

        fun texto(frase: String, altura: Int, tamano: Int, color: Color) {
            pincel.color = color
            pincel.font = Font(Font.SANS_SERIF, Font.BOLD, tamano)
            pincel.drawString(frase, (width - pincel.fontMetrics.stringWidth(frase)) / 2, altura)
        }
        texto("¡Gracias por su atención!", 347, 45, Color.WHITE)
        texto("TURNO DE APLAUSOS CONCEDIDO", 393, 21, menta)

        // Muevo solo el dibujo. Las hélices cambian de ancho para simular el giro.
        val baile = sin(segundos * 3)
        pincel.translate(width / 2 + 95 * baile, 168 + 14 * cos(segundos * 6))
        pincel.rotate(0.14 * baile)
        val aspa = (12 + 45 * abs(cos(segundos * 27))).toInt()
        for (lado in listOf(-1, 1)) {
            val motor = lado * 106
            pincel.color = Color(0x92CAFF)
            pincel.fillRoundRect(lado * 85 - 26, -9, 52, 18, 12, 12)
            pincel.fillRoundRect(motor - 11, -34, 22, 44, 12, 12)
            pincel.color = menta
            pincel.fillRoundRect(motor - aspa, -41, 2 * aspa, 9, 9, 9)
        }
        pincel.color = Color.WHITE
        pincel.fillRoundRect(-77, -46, 154, 97, 56, 56)
        pincel.color = background
        pincel.fillRoundRect(-65, -32, 130, 71, 45, 45)
        pincel.color = menta
        pincel.fillRoundRect(-36, -14, 14, 25, 14, 14)
        if (segundos % 2 < 0.23) pincel.fillRoundRect(19, -4, 22, 6, 6, 6)
        else pincel.fillRoundRect(22, -14, 14, 25, 14, 14)
        pincel.fillArc(-11, 12, 22, 17, 180, 180)
        pincel.dispose()
    }
}
