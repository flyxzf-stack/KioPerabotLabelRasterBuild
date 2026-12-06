package io.github.flyxzstack.kiosperabot.kioperabotlabelraster;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;

import com.google.appinventor.components.annotations.Extension;
import com.google.appinventor.components.annotations.SimpleFunction;
import com.google.appinventor.components.runtime.AndroidNonvisibleComponent;
import com.google.appinventor.components.runtime.ComponentContainer;
import com.google.appinventor.components.runtime.Form;
import com.google.appinventor.components.runtime.errors.YailRuntimeError;
import com.google.appinventor.components.runtime.util.YailList;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

@Extension(
    description = "Membuat label QR dan informasi barang menjadi data raster ESC/POS untuk printer thermal.",
    icon = "icon.png"
)
public class KioPerabotLabelRaster extends AndroidNonvisibleComponent {

  private final Form form;

  public KioPerabotLabelRaster(ComponentContainer container) {
    super(container.$form());
    form = container.$form();
  }

  @SimpleFunction(description = "Membuat data byte ESC/POS raster dari gambar QR dan teks nama, harga, serta kode barang. Gunakan hasilnya pada BluetoothClient.SendBytes.")
  public YailList CreateLabelRaster(String qrPath, String itemName, String itemPrice,
                                    String itemCode, int paperWidth, int qrSize,
                                    int blackThreshold) {
    Bitmap qr = null;
    Bitmap label = null;
    try {
      if (paperWidth < 256 || paperWidth > 576 || paperWidth % 8 != 0) {
        throw new IllegalArgumentException("Lebar kertas harus kelipatan 8, antara 256 dan 576 pixel.");
      }
      if (qrSize < 64 || qrSize > 240) {
        throw new IllegalArgumentException("Ukuran QR harus antara 64 dan 240 pixel.");
      }
      if (blackThreshold < 0 || blackThreshold > 255) {
        throw new IllegalArgumentException("Ambang hitam harus antara 0 dan 255.");
      }

      qr = loadBitmap(qrPath);
      if (qr == null) {
        throw new IllegalArgumentException("Gambar QR tidak dapat dibuka. Periksa PathQR.");
      }

      int margin = 8;
      int textX = qrSize + 2 * margin + 8;
      int textWidth = paperWidth - textX - margin;
      int labelHeight = Math.max(qrSize + 2 * margin, 160);
      labelHeight = ((labelHeight + 7) / 8) * 8;

      label = Bitmap.createBitmap(paperWidth, labelHeight, Bitmap.Config.ARGB_8888);
      Canvas canvas = new Canvas(label);
      canvas.drawColor(Color.WHITE);

      Paint imagePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
      canvas.drawBitmap(qr, null,
          new android.graphics.Rect(margin, margin, margin + qrSize, margin + qrSize), imagePaint);

      Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
      textPaint.setColor(Color.BLACK);
      textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
      textPaint.setTextSize(22f);

      Paint normalPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
      normalPaint.setColor(Color.BLACK);
      normalPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
      normalPaint.setTextSize(20f);

      int y = 30;
      y = drawWrappedText(canvas, itemName == null ? "" : itemName, textPaint,
          textX, y, textWidth, 26, 2);
      y += 5;
      canvas.drawText("Rp " + (itemPrice == null ? "" : itemPrice), textX, y, textPaint);
      y += 30;
      canvas.drawText("Kode: " + (itemCode == null ? "" : itemCode), textX, y, normalPaint);

      return toEscPosRaster(label, blackThreshold);
    } catch (Exception e) {
      throw new YailRuntimeError(e.getMessage() == null ? "Gagal membuat label raster." : e.getMessage(),
          "KioPerabotLabelRaster");
    } finally {
      if (qr != null && !qr.isRecycled()) qr.recycle();
      if (label != null && !label.isRecycled()) label.recycle();
    }
  }

  private Bitmap loadBitmap(String path) throws Exception {
    if (path == null || path.trim().length() == 0) return null;
    String p = path.trim();
    if (p.startsWith("content://")) {
      InputStream in = form.getContentResolver().openInputStream(Uri.parse(p));
      if (in == null) return null;
      try { return BitmapFactory.decodeStream(in); } finally { in.close(); }
    }
    if (p.startsWith("file://")) p = Uri.parse(p).getPath();
    if (p.startsWith("file:/")) p = Uri.parse(p).getPath();
    return BitmapFactory.decodeFile(p);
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

  private YailList toEscPosRaster(Bitmap bitmap, int threshold) {
    int width = bitmap.getWidth();
    int height = bitmap.getHeight();
    int widthBytes = width / 8;
    List<Integer> out = new ArrayList<Integer>();

    // GS v 0: 1D 76 30 m xL xH yL yH
    out.add(29); out.add(118); out.add(48); out.add(0);
    out.add(widthBytes & 255);
    out.add((widthBytes >> 8) & 255);
    out.add(height & 255);
    out.add((height >> 8) & 255);

    for (int y = 0; y < height; y++) {
      for (int xb = 0; xb < widthBytes; xb++) {
        int value = 0;
        for (int bit = 0; bit < 8; bit++) {
          int pixel = bitmap.getPixel(xb * 8 + bit, y);
          int r = Color.red(pixel);
          int g = Color.green(pixel);
          int b = Color.blue(pixel);
          int gray = (r * 299 + g * 587 + b * 114) / 1000;
          if (gray < threshold) value |= (1 << (7 - bit));
        }
        out.add(value);
      }
    }
    // Feed after raster image so the next print starts on a fresh line.
    out.add(10);
    return YailList.makeList(out);
  }
}
