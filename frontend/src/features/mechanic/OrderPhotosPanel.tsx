import { useCallback, useEffect, useState, type SubmitEvent } from 'react'
import { ApiError } from '../../api/errors'
import { Pagination } from '../../layout/Pagination'
import { usePagedList } from '../../layout/usePagedList'
import { checkPhotoFile, PHOTO_MAX_MEGABYTES } from '../vehicles/photoRules'
import { PHOTO_TYPES } from '../vehicles/vehiclesApi'
import { getOrderPhoto, listOrderPhotos, uploadOrderPhoto, type WorkOrderPhoto } from './mechanicApi'

export const PHOTOS_PAGE_SIZE = 6

type ImageResult = { url: string } | { error: string }

/** Downloads one photo with the bearer token and shows it from an object URL, released on unmount. */
function OrderPhotoImage({ orderId, photo }: { orderId: number; photo: WorkOrderPhoto }) {
  const [result, setResult] = useState<ImageResult | null>(null)

  useEffect(() => {
    const controller = new AbortController()
    let url: string | null = null
    getOrderPhoto(orderId, photo.id, controller.signal).then(
      (blob) => {
        if (controller.signal.aborted) return
        url = URL.createObjectURL(blob)
        setResult({ url })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        setResult({ error: error instanceof ApiError ? error.message : 'Loading the photo failed.' })
      },
    )
    return () => {
      controller.abort()
      if (url !== null) URL.revokeObjectURL(url)
    }
  }, [orderId, photo.id])

  if (result === null) return <p role="status">Loading photo...</p>
  if ('error' in result) {
    return (
      <p role="alert" className="form-error">
        {result.error}
      </p>
    )
  }
  return <img className="vehicle-photo" src={result.url} alt={`Photo ${String(photo.id)} uploaded by ${photo.uploadedBy}`} />
}

interface OrderPhotosPanelProps {
  orderId: number
  /** Whether new photos are accepted now (before Paid); the list is always shown. */
  editable: boolean
}

/** The photos of a work order (staff only), newest first and paged, with an upload form while the order accepts them. */
export function OrderPhotosPanel({ orderId, editable }: OrderPhotosPanelProps) {
  const [pageIndex, setPageIndex] = useState(0)
  const [file, setFile] = useState<File | null>(null)
  const [fileError, setFileError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const [uploading, setUploading] = useState(false)
  // A new key empties the file input after a successful upload.
  const [inputKey, setInputKey] = useState(0)

  const loader = useCallback(
    (signal: AbortSignal) => listOrderPhotos(orderId, { page: pageIndex, size: PHOTOS_PAGE_SIZE }, signal),
    [orderId, pageIndex],
  )
  const { page, loading, error, reload } = usePagedList(loader, 'Loading the photos failed. Please try again.')

  async function upload(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault()
    setNotice(null)
    if (file === null) {
      setFileError('Choose a photo first.')
      return
    }
    const problem = checkPhotoFile(file)
    setFileError(problem)
    if (problem !== null) return
    setUploading(true)
    try {
      await uploadOrderPhoto(orderId, file)
      setFile(null)
      setInputKey((value) => value + 1)
      setNotice('Photo uploaded.')
      // The newest photo is the first one of the first page.
      setPageIndex(0)
      reload()
    } catch (failure) {
      setFileError(failure instanceof ApiError ? failure.message : 'Uploading failed. Please try again.')
    } finally {
      setUploading(false)
    }
  }

  return (
    <section aria-labelledby="photos-title" className="account-panel">
      <h2 id="photos-title">Photos</h2>
      {editable ? (
        <form
          className="photo-upload"
          aria-label="Upload a photo"
          noValidate
          onSubmit={(event) => {
            void upload(event)
          }}
        >
          <label htmlFor="order-photo-file">Photo (PNG, JPEG or WebP, at most {PHOTO_MAX_MEGABYTES} MB)</label>
          <input
            key={inputKey}
            id="order-photo-file"
            type="file"
            accept={PHOTO_TYPES.join(',')}
            aria-invalid={fileError !== null}
            aria-describedby={fileError !== null ? 'order-photo-error' : undefined}
            onChange={(event) => {
              const chosen = event.target.files?.[0] ?? null
              setFile(chosen)
              setNotice(null)
              setFileError(chosen === null ? null : checkPhotoFile(chosen))
            }}
          />
          <button type="submit" disabled={uploading || (file !== null && checkPhotoFile(file) !== null)}>
            {uploading ? 'Uploading...' : 'Upload photo'}
          </button>
          {fileError !== null && (
            <p id="order-photo-error" role="alert" className="form-error">
              {fileError}
            </p>
          )}
          {notice !== null && <p className="notice">{notice}</p>}
        </form>
      ) : (
        <p className="notice">Photos can no longer be added once the order is paid, closed or cancelled.</p>
      )}

      {loading && <p role="status">Loading photos...</p>}
      {error !== null && (
        <div role="alert" className="form-error">
          <p>{error}</p>
          <button type="button" onClick={reload}>
            Try again
          </button>
        </div>
      )}
      {page !== null && !loading && page.content.length === 0 && <p>No photos yet.</p>}
      {page !== null && page.content.length > 0 && (
        <>
          <ul className="order-photos" aria-label="Order photos">
            {page.content.map((photo) => (
              <li key={photo.id}>
                <OrderPhotoImage orderId={orderId} photo={photo} />
                <p>
                  <time dateTime={photo.uploadedAt}>{new Date(photo.uploadedAt).toLocaleString()}</time>, {photo.uploadedBy}
                </p>
              </li>
            ))}
          </ul>
          {page.totalPages > 1 && (
            <Pagination
              pageNumber={pageIndex + 1}
              page={page}
              loading={loading}
              noun={{ one: 'photo', many: 'photos' }}
              onPage={(next) => {
                setPageIndex(next - 1)
              }}
            />
          )}
        </>
      )}
    </section>
  )
}
