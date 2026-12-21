/**
 * Packs files chosen in the browser into one zip archive (stored, not compressed), so a whole folder goes to the
 * server as a single upload. File names are UTF-8. Each file is read once, to work out its checksum; the archive
 * itself is a Blob made of the files, so it isn't copied into memory.
 */

/** Folders a scan never reads (as the server's specforge.intel.default-excludes): not uploaded at all. */
export const NEVER_READ = ['.git/', 'node_modules/', 'target/', 'build/', 'dist/', 'out/', '.gradle/', '.idea/', '.vscode/', 'vendor/', 'bin/', 'obj/',
  '.mvn/', 'src/test/', '__tests__/']

export interface Picked {
  /** Path inside the upload, with "/" between folders. */
  path: string
  file: Blob
}

export interface Selection {
  files: Picked[]
  bytes: number
  /** Left out: in a folder scans never read. */
  skipped: number
  /** The chosen folder's name, if a folder was chosen. */
  folder: string | null
}

/** The files of a chosen folder (from an input with webkitdirectory), without the folders scans never read. */
export function selectFolder(list: ArrayLike<File>): Selection {
  const files: Picked[] = []
  let bytes = 0
  let skipped = 0
  let folder: string | null = null
  for (let i = 0; i < list.length; i++) {
    const f = list[i]
    const path = ((f as File & { webkitRelativePath?: string }).webkitRelativePath || f.name).replace(/\\/g, '/')
    folder ??= path.includes('/') ? path.slice(0, path.indexOf('/')) : null
    const lower = `/${path.toLowerCase()}`
    if (NEVER_READ.some((d) => lower.includes(`/${d}`))) {
      skipped++
      continue
    }
    files.push({ path, file: f })
    bytes += f.size
  }
  return { files, bytes, skipped, folder }
}

const CRC_TABLE = (() => {
  const t = new Uint32Array(256)
  for (let n = 0; n < 256; n++) {
    let c = n
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1
    t[n] = c >>> 0
  }
  return t
})()

export function crc32(bytes: Uint8Array, crc = 0): number {
  let c = ~crc >>> 0
  for (let i = 0; i < bytes.length; i++) c = CRC_TABLE[(c ^ bytes[i]) & 0xff] ^ (c >>> 8)
  return ~c >>> 0
}

export function readBytes(blob: Blob): Promise<Uint8Array> {
  if (typeof blob.arrayBuffer === 'function') return blob.arrayBuffer().then((b) => new Uint8Array(b))
  return new Promise((resolve, reject) => {
    const r = new FileReader()
    r.onload = () => resolve(new Uint8Array(r.result as ArrayBuffer))
    r.onerror = () => reject(r.error)
    r.readAsArrayBuffer(blob)
  })
}

/** The archive; {@code onProgress} gets how many files are packed so far. */
export async function buildZip(files: Picked[], onProgress?: (done: number, total: number) => void): Promise<Blob> {
  if (files.length > 65535) throw new Error(`${files.length} files: an upload can hold at most 65,535. Choose a smaller folder, or upload a .zip.`)
  const encoder = new TextEncoder()
  const parts: BlobPart[] = []
  const central: Uint8Array<ArrayBuffer>[] = []
  let offset = 0
  for (let i = 0; i < files.length; i++) {
    const { path, file } = files[i]
    const name = encoder.encode(path) as Uint8Array<ArrayBuffer>
    const crc = crc32(await readBytes(file))
    const size = file.size
    if (offset + size > 0xfffffff0) throw new Error('The folder is larger than 4 GB: upload a smaller folder.')
    const local = new DataView(new ArrayBuffer(30))
    local.setUint32(0, 0x04034b50, true)
    local.setUint16(4, 20, true) // version needed
    local.setUint16(6, 0x0800, true) // UTF-8 names
    local.setUint16(8, 0, true) // stored
    local.setUint16(10, 0, true) // time
    local.setUint16(12, 0x21, true) // date: 1980-01-01
    local.setUint32(14, crc, true)
    local.setUint32(18, size, true)
    local.setUint32(22, size, true)
    local.setUint16(26, name.length, true)
    local.setUint16(28, 0, true)
    parts.push(local.buffer, name, file)

    const entry = new DataView(new ArrayBuffer(46))
    entry.setUint32(0, 0x02014b50, true)
    entry.setUint16(4, 20, true)
    entry.setUint16(6, 20, true)
    entry.setUint16(8, 0x0800, true)
    entry.setUint16(10, 0, true)
    entry.setUint16(12, 0, true)
    entry.setUint16(14, 0x21, true)
    entry.setUint32(16, crc, true)
    entry.setUint32(20, size, true)
    entry.setUint32(24, size, true)
    entry.setUint16(28, name.length, true)
    entry.setUint32(42, offset, true)
    const record = new Uint8Array(46 + name.length)
    record.set(new Uint8Array(entry.buffer), 0)
    record.set(name, 46)
    central.push(record)

    offset += 30 + name.length + size
    onProgress?.(i + 1, files.length)
  }
  const centralSize = central.reduce((n, c) => n + c.length, 0)
  const end = new DataView(new ArrayBuffer(22))
  end.setUint32(0, 0x06054b50, true)
  end.setUint16(8, files.length, true)
  end.setUint16(10, files.length, true)
  end.setUint32(12, centralSize, true)
  end.setUint32(16, offset, true)
  return new Blob([...parts, ...central, end.buffer], { type: 'application/zip' })
}
