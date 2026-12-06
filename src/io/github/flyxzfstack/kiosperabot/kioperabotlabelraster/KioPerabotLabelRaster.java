package io.github.flyxzstack.kiosperabot.kioperabotlabelraster;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;

import com.google.appinventor.components.annotations.Extension;
import com.google.appinventor.components.annotations.SimpleFunction;
import com.google.appinventor.components.runtime.AndroidNonvisibleComponent;
import com.google.appinventor.components.runtime.ComponentContainer;
import com.google.appinventor.components.runtime.Form;
import com.google.appinventor.components.runtime.errors.YailRuntimeError;
import com.google.appinventor.components.runtime.util.YailList;
import com.google.appinventor.components.runtime.util.MediaUtil;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

@Extension(
    description = "Membuat label QR dan informasi barang menjadi data raster ESC/POS untuk printer thermal 58 mm.",
    icon = "icon.png"
)
public class KioPerabotLabelRaster extends AndroidNonvisibleComponent {

  private final Form form;

  public KioPerabotLabelRaster(ComponentContainer container) {
    super(container.$form());
    form = container.$form();
  }

  @SimpleFunction(
      description = "Membuat data byte ESC/POS raster dari gambar QR dan teks nama, harga, serta kode barang. Hasilnya dikirim ke BluetoothClient.SendBytes."
  )
  public YailList CreateLabelRaster(
      String qrPath, String itemName, String itemPrice, String itemCode,
      int paperWidth, int qrSize, int blackThreshold) {

    Bitmap qr = null;
    Bitmap label = null;

    try {
      if (paperWidth < 256 || paperWidth > 576 || paperWidth % 8 != 0) {
        throw new IllegalArgumentException(
            "paperWidth harus kelipatan 8, antara 256 sampai 576 pixel.");
      }
      if (qrSize < 64 || qrSize > 240 || qrSize + 32 >= paperWidth) {
        throw new IllegalArgumentException(
            "qrSize harus 64-240 pixel dan harus menyisakan ruang untuk teks.");
      }
      if (blackThreshold < 0 || blackThreshold > 255) {
        throw new IllegalArgumentException(
            "blackThreshold harus antara 0 sampai 255.");
      }

      qr = loadBitmap(qrPath);
      if (qr == null) {
        throw new IllegalArgumentException(
            "File QR tidak ditemukan atau tidak bisa dibaca. Path diterima: "
            + safeText(qrPath)
            + ". Pastikan GenerateBarCode sudah selesai dan PathQR menunjuk file PNG yang benar.");
      }

      int margin = 8;
      int textX = qrSize + (2 * margin) + 8;
      int textWidth = paperWidth - textX - margin;
      if (textWidth < 80) {
        throw new IllegalArgumentException(
            "Ruang teks terlalu sempit. Kecilkan qrSize atau perbesar paperWidth.");
      }

      int labelHeight = Math.max(qrSize + (2 * margin), 160);
      labelHeight = ((labelHeight + 7) / 8) * 8;

      label = Bitmap.createBitmap(
          paperWidth, labelHeight, Bitmap.Config.ARGB_8888);
      Canvas canvas = new Canvas(label);
      canvas.drawColor(Color.WHITE);

      Paint imagePaint = new Paint(
          Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
      canvas.drawBitmap(qr, null,
          new android.graphics.Rect(
              margin, margin, margin + qrSize, margin + qrSize),
          imagePaint);

      Paint namePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
      namePaint.setColor(Color.BLACK);
      namePaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
      namePaint.setTextSize(22f);

      Paint detailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
      detailPaint.setColor(Color.BLACK);
      detailPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
      detailPaint.setTextSize(18f);

      int y = 30;
      y = drawWrappedText(canvas, safeText(itemName), namePaint,
          textX, y, textWidth, 26, 2);
      y += 5;
      canvas.drawText("Rp " + formatPrice(itemPrice), textX, y, namePaint);
      y += 28;
      canvas.drawText("Kode: " + safeText(itemCode), textX, y, detailPaint);

      return toEscPosRaster(label, blackThreshold);

    } catch (Exception e) {
      String message = e.getMessage();
      if (message == null || message.trim().length() == 0) {
        message = "Gagal membuat label raster.";
      }
      throw new YailRuntimeError(message, "KioPerabotLabelRaster");

    } finally {
      if (qr != null && !qr.isRecycled()) qr.recycle();
      if (label != null && !label.isRecycled()) label.recycle();
    }
  }

  /*
   * Membaca gambar menggunakan mekanisme media MIT App Inventor terlebih dahulu.
   * Ini penting untuk file yang dibuat oleh File component dengan Scope App.
   * Jika gagal, coba pembacaan langsung sebagai cadangan.
   */
  private Bitmap loadBitmap(String inputPath) throws Exception {
    if (inputPath == null || inputPath.trim().length() == 0) {
      return null;
    }

    String path = inputPath.trim();

    // Percobaan pertama: pembaca file/media resmi MIT App Inventor.
    try {
      BitmapDrawable drawable = MediaUtil.getBitmapDrawable(form, path);
      if (drawable != null && drawable.getBitmap() != null) {
        return drawable.getBitmap();
      }
    } catch (Exception ignored) {
      // Lanjutkan ke metode pembacaan cadangan di bawah.
    }

    // Tangani URI content:// secara langsung.
    if (path.startsWith("content://")) {
      InputStream input = form.getContentResolver()
          .openInputStream(Uri.parse(path));
      if (input == null) {
        return null;
      }
      try {
        return BitmapFactory.decodeStream(input);
      } finally {
        input.close();
      }
    }

    // Ubah file URI menjadi path filesystem.
    if (path.startsWith("file://") || path.startsWith("file:/")) {
      path = Uri.parse(path).getPath();
    }

    // Coba path lengkap yang diberikan dari blok PathQR.
    Bitmap bitmap = decodeFile(path);
    if (bitmap != null) {
      return bitmap;
    }

    // Coba nama file di folder privat eksternal aplikasi.
    String fileName = new File(path).getName();

    File externalDir = form.getExternalFilesDir(null);
    if (externalDir != null) {
      bitmap = decodeFile(
          new File(externalDir, fileName).getAbsolutePath());
      if (bitmap != null) {
        return bitmap;
      }
    }

    // Coba folder internal aplikasi.
    File internalDir = form.getFilesDir();
    if (internalDir != null) {
      bitmap = decodeFile(
          new File(internalDir, fileName).getAbsolutePath());
      if (bitmap != null) {
        return bitmap;
      }
    }

    return null;
  }

  private Bitmap decodeFile(String path) throws Exception {
    if (path == null || path.trim().length() == 0) {
      return null;
    }

    File file = new File(path);
    if (!file.exists() || !file.isFile() || !file.canRead()) {
      return null;
    }

    FileInputStream input = new FileInputStream(file);
    try {
      BitmapFactory.Options options = new BitmapFactory.Options();
      options.inPreferredConfig = Bitmap.Config.ARGB_8888;
      return BitmapFactory.decodeStream(input, null, options);
    } finally {
      input.close();
    }
  }

  private String safeText(String value) {
    return value == null ? "" : value.trim();
  }

  /* Mengubah 126000 menjadi 126.000 untuk tampilan harga label. */
  private String formatPrice(String value) {
    String text = safeText(value);
    if (text.length() == 0) {
      return "";
    }

    String digits = text.replaceAll("[^0-9]", "");
    if (digits.length() == 0) {
      return text;
    }

    StringBuilder result = new StringBuilder();
    int firstGroup = digits.length() % 3;
    if (firstGroup == 0) {
      firstGroup = 3;
    }

    result.append(digits.substring(0, firstGroup));
    for (int i = firstGroup; i < digits.length(); i += 3) {
      result.append('.');
      result.append(digits.substring(i, i + 3));
    }
    return result.toString();
  }

  private int drawWrappedText(Canvas canvas, String text, Paint paint,
      int x, int y, int maxWidth, int lineHeight, int maxLines) {

    if (text == null || text.length() == 0) return y;

    String[] words = text.split("\\s+");
    String line = "";
    int lines = 0;

    for (String word : words) {
      String test = line.length() == 0 ? word : line + " " + word;
      if (paint.measureText(test) > maxWidth && line.length() > 0) {
        canvas.drawText(line, x, y, paint);
        y += lineHeight;
        lines++;
        line = word;
        if (lines >= maxLines) return y;
      } else {
        line = test;
      }
    }

    if (line.length() > 0 && lines < maxLines) {
      canvas.drawText(line, x, y, paint);
      y += lineHeight;
    }
    return y;
  }

  /* ESC/POS GS v 0: 1D 76 30 m xL xH yL yH [data]. Bit 1 = titik hitam. */
  private YailList toEscPosRaster(Bitmap bitmap, int threshold) {
    int width = bitmap.getWidth();
    int height = bitmap.getHeight();
    int widthBytes = width / 8;
    List<Integer> output = new ArrayList<Integer>();

    output.add(29);
    output.add(118);
    output.add(48);
    output.add(0);
    output.add(widthBytes & 255);
    output.add((widthBytes >> 8) & 255);
    output.add(height & 255);
    output.add((height >> 8) & 255);

    for (int y = 0; y < height; y++) {
      for (int byteX = 0; byteX < widthBytes; byteX++) {
        int value = 0;
        for (int bit = 0; bit < 8; bit++) {
          int pixel = bitmap.getPixel(byteX * 8 + bit, y);
          int gray = (Color.red(pixel) * 299
              + Color.green(pixel) * 587
              + Color.blue(pixel) * 114) / 1000;
          if (gray < threshold) value |= (1 << (7 - bit));
        }
        output.add(value);
      }
    }

    output.add(10);
    return YailList.makeList(output);
  }
}
