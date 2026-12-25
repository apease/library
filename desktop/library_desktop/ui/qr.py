"""QR codes for pairing, drawn with ``python3-qrcode`` when it is installed."""

from gi.repository import Gdk, GLib


def qr_texture(text: str, scale: int = 8) -> Gdk.Texture | None:
    """A QR code for ``text``, or None when the qrcode package is missing."""
    try:
        import qrcode
    except ImportError:
        return None
    code = qrcode.QRCode(border=2, box_size=scale, error_correction=qrcode.constants.ERROR_CORRECT_M)
    code.add_data(text)
    code.make(fit=True)
    image = code.make_image(fill_color="black", back_color="white").get_image().convert("RGB")
    data = GLib.Bytes.new(image.tobytes())
    return Gdk.MemoryTexture.new(image.width, image.height, Gdk.MemoryFormat.R8G8B8, data, image.width * 3)
