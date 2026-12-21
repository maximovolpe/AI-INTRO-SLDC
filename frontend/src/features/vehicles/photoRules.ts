import { PHOTO_MAX_BYTES, PHOTO_TYPES } from './vehiclesApi'

export const PHOTO_MAX_MEGABYTES = PHOTO_MAX_BYTES / (1024 * 1024)

/**
 * Client-side convenience checks shared by vehicle and work order photos (the server has the same 5 MB limit and image
 * types for both); the server decides the type from the bytes and enforces the size again (413).
 */
export function checkPhotoFile(file: File): string | null {
  if (file.size > PHOTO_MAX_BYTES) {
    return `The file is larger than ${String(PHOTO_MAX_MEGABYTES)} MB. Choose a smaller photo.`
  }
  if (!(PHOTO_TYPES as readonly string[]).includes(file.type)) return 'Choose a PNG, JPEG or WebP image.'
  if (file.size === 0) return 'The file is empty.'
  return null
}
