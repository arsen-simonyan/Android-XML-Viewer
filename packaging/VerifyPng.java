import java.io.File;
import javax.imageio.ImageIO;

class VerifyPng {
    public static void main(String[] args) throws Exception {
        var image = ImageIO.read(new File(args[0]));
        if (image == null || image.getWidth() != 1080 || image.getHeight() != 1920) {
            throw new AssertionError("Expected a 1080 × 1920 PNG from the installed viewer");
        }
        int card = 0;
        int text = 0;
        for (int y = 25; y < 450; y++) {
            for (int x = 20; x < 1050; x++) {
                int pixel = image.getRGB(x, y);
                if (pixel == 0xff46ab85) card++;
                if (pixel == 0xffffffff) text++;
            }
        }
        if (image.getRGB(5, 5) != 0xff203552 || card < 10000 || text < 500) {
            throw new AssertionError("Expected pixels from the color resource, included layout and string resource");
        }
        System.out.printf("Verified Android Layout pixels. Included card: %d. Text: %d.%n", card, text);
    }
}
