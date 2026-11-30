import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Kelas utilitas untuk menghitung hash SHA-256 (integritas data)
 * dan throughput transfer jaringan (Mbps).
 */
public class HashUtil {

    private static final int BUFFER_SIZE = 4096;

    /**
     * Menghitung nilai hash SHA-256 dari sebuah file dan mengembalikannya
     * dalam bentuk string heksadesimal huruf kecil (64 karakter).
     */
    public static String sha256(File file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("Algoritma SHA-256 tidak tersedia di JVM.", e);
        }

        byte[] buffer = new byte[BUFFER_SIZE];
        try (FileInputStream fis = new FileInputStream(file)) {
            int bytesRead;
            while ((bytesRead = fis.read(buffer)) != -1) {
                digest.update(buffer, 0, bytesRead);
            }
        }

        byte[] hashBytes = digest.digest();
        StringBuilder hex = new StringBuilder();
        for (byte b : hashBytes) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    /**
     * Menghitung throughput dalam Megabits per second (Mbps).
     * Rumus: (bytes * 8 bit) / (waktu_detik * 1.000.000).
     * Standar jaringan menggunakan basis desimal 1 Mbps = 10^6 bit/detik.
     */
    public static double mbps(long bytes, long nanos) {
        if (bytes <= 0 || nanos <= 0) {
            return 0.0;
        }
        double seconds = nanos / 1_000_000_000.0;
        double megabits = (bytes * 8.0) / 1_000_000.0;
        return megabits / seconds;
    }
}
