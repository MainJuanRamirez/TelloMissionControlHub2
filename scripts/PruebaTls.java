// Arranca dos extremos TLS locales para comprobar cuándo se acepta el certificado.
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.*;

class PruebaTls {
    static final char[] CLAVE = leerClave();

    static char[] leerClave() {
        var clave = System.getenv("TELLO_RA5_PROOF_PASS");
        if (clave != null) return clave.toCharArray();
        var consola = System.console();
        if (consola == null) {
            throw new IllegalStateException("Ejecuta la prueba desde una terminal interactiva");
        }
        return consola.readPassword("Contraseña común de los almacenes de prueba: ");
    }

    static KeyStore abrir(Path ruta) throws Exception {
        var almacen = KeyStore.getInstance("PKCS12");
        try (var entrada = Files.newInputStream(ruta)) {
            almacen.load(entrada, CLAVE);
        }
        return almacen;
    }

    // Abrimos un servidor temporal y un cliente que intenta entrar.
    // El servidor espera un byte para comprobar que la conexión válida también permite enviar datos.
    static void comprobar(SSLContext servidor, SSLContext cliente, String nombre,
                          boolean debeConectar) throws Exception {
        try (var ejecutor = Executors.newSingleThreadExecutor();
             var escucha = (SSLServerSocket) servidor.getServerSocketFactory()
                     .createServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            escucha.setSoTimeout(3000);
            var ladoServidor = ejecutor.submit(() -> {
                try (var socket = (SSLSocket) escucha.accept()) {
                    socket.setSoTimeout(3000);
                    socket.startHandshake();
                    return socket.getInputStream().read() == 'A';
                } catch (SSLException error) {
                    if (debeConectar) throw error;
                    return false;
                }
            });
            boolean conectado = false;
            try (var transporte = new Socket(InetAddress.getLoopbackAddress(), escucha.getLocalPort());
                 var tls = (SSLSocket) cliente.getSocketFactory()
                         .createSocket(transporte, nombre, escucha.getLocalPort(), true)) {
                tls.setSoTimeout(3000);
                var parametros = tls.getSSLParameters();
                // Confiar en un certificado no basta: su nombre o dirección también debe coincidir.
                parametros.setEndpointIdentificationAlgorithm("HTTPS");
                tls.setSSLParameters(parametros);
                tls.startHandshake();
                conectado = true;
                tls.getOutputStream().write('A');
                System.out.println("Negociado " + tls.getSession().getProtocol() + " con " + nombre);
            } catch (SSLHandshakeException error) {
                if (debeConectar) throw error;
                System.out.println("Handshake rechazado para " + nombre);
            }
            if (conectado != debeConectar || ladoServidor.get(5, TimeUnit.SECONDS) != debeConectar) {
                throw new AssertionError(nombre);
            }
        }
    }

    // El programa recibe la carpeta de certificados y prueba un cliente permitido y dos rechazos.
    public static void main(String[] args) throws Exception {
        var ruta = Path.of(args[0]);
        var identidades = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        identidades.init(abrir(ruta.resolve("broker.p12")), CLAVE);
        var confianza = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        confianza.init(abrir(ruta.resolve("confianza.p12")));
        var servidor = SSLContext.getInstance("TLS");
        servidor.init(identidades.getKeyManagers(), null, null);
        var cliente = SSLContext.getInstance("TLS");
        cliente.init(null, confianza.getTrustManagers(), null);

        // El primer caso funciona. Los otros cambian uno de los requisitos de confianza para ver cuándo Java rechaza la conexión.
        comprobar(servidor, cliente, "127.0.0.1", true);
        comprobar(servidor, cliente, "otro.example", false);
        comprobar(servidor, SSLContext.getDefault(), "127.0.0.1", false);
    }
}
