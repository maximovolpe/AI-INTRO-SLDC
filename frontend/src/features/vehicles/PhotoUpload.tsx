import { useEffect, useState, type SubmitEvent } from 'react'
import { ApiError } from '../../api/errors'
import { checkPhotoFile as checkFile, PHOTO_MAX_MEGABYTES as MAX_MEGABYTES } from './photoRules'
import { getVehiclePhoto, PHOTO_TYPES, uploadVehiclePhoto } from './vehiclesApi'

type PhotoResult = { key: string; url: string | null } | { key: string; error: string }

interface VehiclePhotoProps {
  vehicleId: number
  /** Alternative text of the image. */
  description: string
  /** Changes after an upload, so the image is fetched again. */
  version: number
}

/**
 * The vehicle's photo. The download needs the bearer token, so it is fetched through the API client and shown from an
 * object URL (released when the photo is replaced or the card closes). 404 means the vehicle has no photo.
 */
export function VehiclePhoto({ vehicleId, description, version }: VehiclePhotoProps) {
  const [result, setResult] = useState<PhotoResult | null>(null)
  const key = `${String(vehicleId)}:${String(version)}`

  useEffect(() => {
    const controller = new AbortController()
    let url: string | null = null
    getVehiclePhoto(vehicleId, controller.signal).then(
      (blob) => {
        if (controller.signal.aborted) return
        url = blob === null ? null : URL.createObjectURL(blob)
        setResult({ key, url })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setResult({ key, error: error instanceof ApiError ? error.message : 'Loading the photo failed.' })
      },
    )
    return () => {
      controller.abort()
      if (url !== null) URL.revokeObjectURL(url)
    }
  }, [vehicleId, key])

  const current = result !== null && result.key === key ? result : null
  if (current === null) return <p role="status">Loading photo...</p>
  if ('error' in current) {
    return (
      <p role="alert" className="form-error">
        {current.error}
      </p>
    )
  }
  if (current.url === null) return <p>No photo yet.</p>
  return <img className="vehicle-photo" src={current.url} alt={description} />
}

interface PhotoUploadProps {
  vehicleId: number
  onUploaded: () => void
}

/** ADMIN form that attaches or replaces the vehicle's photo (multipart part `file`). */
export function PhotoUpload({ vehicleId, onUploaded }: PhotoUploadProps) {
  const [file, setFile] = useState<File | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [uploading, setUploading] = useState(false)
  // A new key empties the file input after a successful upload.
  const [inputKey, setInputKey] = useState(0)

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    setNotice(null)
    if (file === null) {
      setError('Choose a photo first.')
      return
    }
    const problem = checkFile(file)
    setError(problem)
    if (problem !== null) return

    setUploading(true)
    try {
      await uploadVehiclePhoto(vehicleId, file)
      setFile(null)
      setInputKey((value) => value + 1)
      setNotice('Photo uploaded.')
      onUploaded()
    } catch (failure) {
      setError(failure instanceof ApiError ? failure.message : 'Uploading failed. Please try again.')
    } finally {
      setUploading(false)
    }
  }

  return (
    <form
      className="photo-upload"
      noValidate
      onSubmit={(event) => {
        void submit(event)
      }}
    >
      <label htmlFor="vehicle-photo-file">Photo (PNG, JPEG or WebP, at most {MAX_MEGABYTES} MB)</label>
      <input
        key={inputKey}
        id="vehicle-photo-file"
        type="file"
        accept={PHOTO_TYPES.join(',')}
        aria-invalid={error !== null}
        aria-describedby={error !== null ? 'vehicle-photo-error' : undefined}
        onChange={(event) => {
          const chosen = event.target.files?.[0] ?? null
          setFile(chosen)
          setNotice(null)
          setError(chosen === null ? null : checkFile(chosen))
        }}
      />
      <button type="submit" disabled={uploading || (file !== null && checkFile(file) !== null)}>
        {uploading ? 'Uploading...' : 'Upload photo'}
      </button>
      {error !== null && (
        <p id="vehicle-photo-error" role="alert" className="form-error">
          {error}
        </p>
      )}
      {notice !== null && <p className="notice">{notice}</p>}
    </form>
  )
}
