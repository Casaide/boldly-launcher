// Boldly's bridge to zxing-cpp: find the codes on a brightness image, and
// draw one code as modules. Kotlin side: codes/Native.kt.
#include <jni.h>
#include <string>
#include <vector>

#include "BitMatrix.h"
#include "MultiFormatWriter.h"
#include "ReadBarcode.h"

using namespace ZXing;

static jstring str(JNIEnv* env, const std::string& s)
{
	// NewStringUTF wants modified UTF-8; going through bytes keeps any text.
	jbyteArray bytes = env->NewByteArray((jsize)s.size());
	env->SetByteArrayRegion(bytes, 0, (jsize)s.size(), (const jbyte*)s.data());
	jclass cls = env->FindClass("java/lang/String");
	jmethodID ctor = env->GetMethodID(cls, "<init>", "([BLjava/lang/String;)V");
	jstring utf8 = env->NewStringUTF("UTF-8");
	return (jstring)env->NewObject(cls, ctor, bytes, utf8);
}

// Every code found, as [text, format, text, format, ...]; empty when none.
extern "C" JNIEXPORT jobjectArray JNICALL
Java_casa_cassidy_boldly_codes_Native_read(JNIEnv* env, jclass, jbyteArray lum, jint width, jint height, jint stride, jboolean squares)
{
	jclass cls = env->FindClass("java/lang/String");
	std::vector<std::pair<std::string, std::string>> found;
	try {
		jbyte* px = env->GetByteArrayElements(lum, nullptr);
		ImageView image((const uint8_t*)px, width, height, ImageFormat::Lum, stride);
		auto options = ReaderOptions().setTryHarder(true).setTryRotate(true).setTryInvert(true).setTryDownscale(true);
		if (squares)
			options.setFormats(BarcodeFormat::QRCode | BarcodeFormat::Aztec | BarcodeFormat::DataMatrix);
		for (auto& b : ReadBarcodes(image, options))
			if (b.isValid())
				found.emplace_back(b.text(), std::string(EnumName(b.format())));
		env->ReleaseByteArrayElements(lum, px, JNI_ABORT);
	} catch (...) {
		found.clear();
	}
	jobjectArray out = env->NewObjectArray((jsize)found.size() * 2, cls, nullptr);
	for (size_t i = 0; i < found.size(); i++) {
		env->SetObjectArrayElement(out, (jsize)(i * 2), str(env, found[i].first));
		env->SetObjectArrayElement(out, (jsize)(i * 2 + 1), str(env, found[i].second));
	}
	return out;
}

// One code drawn as [width, height, module, module, ...] (1 is dark), no
// margin; null when the text can't be that kind of code.
extern "C" JNIEXPORT jintArray JNICALL
Java_casa_cassidy_boldly_codes_Native_draw(JNIEnv* env, jclass, jbyteArray utf8, jstring format)
{
	try {
		jsize n = env->GetArrayLength(utf8);
		std::string text(n, '\0');
		env->GetByteArrayRegion(utf8, 0, n, (jbyte*)text.data());
		const char* f = env->GetStringUTFChars(format, nullptr);
		BarcodeFormat bf = BarcodeFormatFromString(f);
		env->ReleaseStringUTFChars(format, f);
		if (bf == BarcodeFormat::None)
			return nullptr;
		BitMatrix m = MultiFormatWriter(bf).setMargin(0).setEncoding(CharacterSet::UTF8).encode(text, 0, 0);
		int w = m.width(), h = m.height();
		std::vector<jint> out(2 + (size_t)w * h);
		out[0] = w;
		out[1] = h;
		for (int y = 0; y < h; y++)
			for (int x = 0; x < w; x++)
				out[2 + (size_t)y * w + x] = m.get(x, y) ? 1 : 0;
		jintArray arr = env->NewIntArray((jsize)out.size());
		env->SetIntArrayRegion(arr, 0, (jsize)out.size(), out.data());
		return arr;
	} catch (...) {
		return nullptr;
	}
}
