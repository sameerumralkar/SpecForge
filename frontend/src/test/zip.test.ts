import { describe, expect, it } from 'vitest'
import { buildZip, crc32, readBytes, selectFolder } from '../lib/zip'

const file = (path: string, text: string) => {
  const f = new File([text], path.split('/').pop()!)
  Object.defineProperty(f, 'webkitRelativePath', { value: path })
  return f
}

/** Reads a zip's central directory and each entry's stored bytes: what a server's unzip would see. */
async function unzip(blob: Blob): Promise<Record<string, string>> {
  const bytes = await readBytes(blob)
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength)
  const end = bytes.length - 22
  expect(view.getUint32(end, true)).toBe(0x06054b50)
  const count = view.getUint16(end + 10, true)
  let at = view.getUint32(end + 16, true)
  const out: Record<string, string> = {}
  const decoder = new TextDecoder()
  for (let i = 0; i < count; i++) {
    expect(view.getUint32(at, true)).toBe(0x02014b50)
    const crc = view.getUint32(at + 16, true)
    const size = view.getUint32(at + 24, true)
    const nameLength = view.getUint16(at + 28, true)
    const local = view.getUint32(at + 42, true)
    const name = decoder.decode(bytes.subarray(at + 46, at + 46 + nameLength))
    expect(view.getUint32(local, true)).toBe(0x04034b50)
    const data = bytes.subarray(local + 30 + view.getUint16(local + 26, true), local + 30 + view.getUint16(local + 26, true) + size)
    expect(crc32(data)).toBe(crc)
    out[name] = decoder.decode(data)
    at += 46 + nameLength
  }
  return out
}

describe('Uploading a folder', () => {
  it('leaves out the folders scans never read, and keeps the paths', () => {
    const s = selectFolder([file('orders/src/main/java/Order.java', 'class Order {}'), file('orders/node_modules/x/index.js', 'x'),
      file('orders/.git/config', '[core]'), file('orders/src/test/java/OrderTest.java', 'test'), file('orders/openapi.yaml', 'openapi: 3.1.0')])
    expect(s.folder).toBe('orders')
    expect(s.files.map((f) => f.path)).toEqual(['orders/src/main/java/Order.java', 'orders/openapi.yaml'])
    expect(s.skipped).toBe(3)
    expect(s.bytes).toBe('class Order {}'.length + 'openapi: 3.1.0'.length)
  })

  it('packs the files into a zip any unzip reads, with UTF-8 names and correct checksums', async () => {
    const s = selectFolder([file('orders/src/Order.java', 'class Order {}'), file('orders/docs/Größe.md', 'ünïcode'), file('orders/empty.txt', '')])
    const progress: number[] = []
    const zip = await buildZip(s.files, (done) => progress.push(done))
    expect(zip.type).toBe('application/zip')
    expect(progress).toEqual([1, 2, 3])
    expect(await unzip(zip)).toEqual({ 'orders/src/Order.java': 'class Order {}', 'orders/docs/Größe.md': 'ünïcode', 'orders/empty.txt': '' })
  })

  it('computes the standard CRC-32', () => {
    expect(crc32(new TextEncoder().encode('123456789'))).toBe(0xcbf43926)
  })
})
