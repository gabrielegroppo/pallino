/*
 * The photo shown in place of the user's initials (ProfilePhoto.kt): the middle square of a picture, small, kept by this
 * browser alone. Neither backups nor Pallino Cloud carry it, and Erase takes it away. It is read at once from localStorage,
 * so the initials never flash before it.
 */

const KEY = 'pallino.photo';
/** The largest circle it is shown in is 56 px: enough for the densest screens. */
const SIZE = 256;

function kept(): string | null {
	try {
		const url = localStorage.getItem(KEY);
		return url?.startsWith('data:image/jpeg') ? url : null;
	} catch {
		return null;
	}
}

class ProfilePhoto {
	/** Its address, null when there is none. */
	url = $state.raw(kept());

	constructor() {
		// changed in another tab
		if (typeof window !== 'undefined') window.addEventListener('storage', (e) => (e.key === KEY || e.key === null) && (this.url = kept()));
	}

	/** [picture] becomes the photo; false when it can't be read, or can't be kept. */
	async choose(picture: Blob): Promise<boolean> {
		let bitmap: ImageBitmap | null = null;
		try {
			// turned as its camera says
			bitmap = await createImageBitmap(picture, { imageOrientation: 'from-image' });
			const side = Math.min(bitmap.width, bitmap.height);
			const canvas = document.createElement('canvas');
			canvas.width = canvas.height = Math.min(side, SIZE);
			const ctx = canvas.getContext('2d')!;
			ctx.fillStyle = '#fff';
			ctx.fillRect(0, 0, canvas.width, canvas.height);
			ctx.imageSmoothingQuality = 'high';
			ctx.drawImage(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side, 0, 0, canvas.width, canvas.height);
			const url = canvas.toDataURL('image/jpeg', 0.9);
			localStorage.setItem(KEY, url);
			this.url = url;
			return true;
		} catch {
			return false;
		} finally {
			bitmap?.close();
		}
	}

	/** Back to the initials. */
	remove() {
		this.url = null;
		try {
			localStorage.removeItem(KEY);
		} catch {
			// nothing was kept
		}
	}
}

export const profilePhoto = new ProfilePhoto();
