package ru.gosha.akvilontv;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.util.EnumMap;
/** Exact public author site only. Entirely local QR, no request/tracking. */
final class AuthorQr {
 static final String URL="https://e-klimov.ru";
 static BitMatrix encode(int side)throws WriterException{if(side<96||side>1024)throw new IllegalArgumentException();EnumMap<EncodeHintType,Object> hints=new EnumMap<>(EncodeHintType.class);hints.put(EncodeHintType.MARGIN,4);return new QRCodeWriter().encode(URL,BarcodeFormat.QR_CODE,side,side,hints);}
}
