// 内置服务的启动垫片（bootstrap）。
//
// nodejs-mobile 编出来的 libnode 没有编 ICU：Intl 是 undefined，
// 而项目里 shanxi / xinjiang 两个抓取模块要用 Intl.DateTimeFormat 取「上海时区的年月日」。
// 这里补一个只做年月日的最小实现，其余行为与线上服务器一致。
// String.prototype.normalize 在这个构建里存在但为空实现，对台名归一化影响可忽略。
//
// 这个文件由 scripts/sync-upstream.sh 复制进 third_party/iptv-project 并作为 node 入口，
// 不改上游 app.js 一行——它最后 await import 上游入口，载荷与线上服务器一致。
// 若改动了启动参数而没同步改这里，垫片会悄悄失效（历史上前端就踩过：args 写的是 app.js）。

// —— 运行时能力自检：装机后 logcat 里 grep [compat] 即可确认本垫片是否真的接上了 ——
{
  const hasIntl = typeof globalThis.Intl !== 'undefined'
  let unicodeProp = false
  try {
    // libnode 无 ICU 时 V8 会在编译期就抛 SyntaxError，所以必须在这里 try
    new RegExp('\\p{L}', 'u')
    unicodeProp = true
  } catch {
    unicodeProp = false
  }
  console.log(`[compat] bootstrap 已接管入口 Intl=${hasIntl} unicodePropertyEscape=${unicodeProp}`)
}

if (typeof globalThis.Intl === 'undefined') {
  const ZONE_OFFSET_MINUTES = {
    'Asia/Shanghai': 480,
    'Asia/Urumqi': 480,
    'Asia/Hong_Kong': 480,
    UTC: 0,
    'Etc/UTC': 0,
  }
  const pad2 = (value) => String(value).padStart(2, '0')

  class DateTimeFormat {
    constructor(locale, options = {}) {
      this.locale = locale || 'en-CA'
      this.options = options
    }

    formatToParts(date = new Date()) {
      const zone = this.options.timeZone
      const offsetMinutes = Object.prototype.hasOwnProperty.call(ZONE_OFFSET_MINUTES, zone)
        ? ZONE_OFFSET_MINUTES[zone]
        : -new Date().getTimezoneOffset()
      const shifted = new Date(new Date(date).getTime() + offsetMinutes * 60_000)
      return [
        { type: 'year', value: String(shifted.getUTCFullYear()) },
        { type: 'literal', value: '-' },
        { type: 'month', value: pad2(shifted.getUTCMonth() + 1) },
        { type: 'literal', value: '-' },
        { type: 'day', value: pad2(shifted.getUTCDate()) },
      ]
    }

    format(date = new Date()) {
      return this.formatToParts(date).map((part) => part.value).join('')
    }

    resolvedOptions() {
      return {
        locale: this.locale,
        timeZone: this.options.timeZone || 'UTC',
        ...this.options,
      }
    }
  }

  globalThis.Intl = { DateTimeFormat }
  console.log('[compat] 运行时无 ICU，已注入最小 Intl.DateTimeFormat 实现')
}

// 同一份构建里 TextDecoder 只走 UTF-8 快路径，且不接受 fatal 选项：
// jlntv / nmtv / liaoning 三个模块要解自己解密出来的 UTF-8 字节，
// utils/externalSources.js 则靠 fatal 抛错来判定「不是 UTF-8、回退 GBK」。
// 直接崩会让整个抓取模块失败，所以这里自己实现一个兼容层：
//   - fatal 语义用 buffer.isUtf8() 手写兑现，非 UTF-8 仍然抛错，嗅探逻辑不变；
//   - gbk / gb18030 / big5 这类要 ICU 的编码退回有损 UTF-8，宁可乱码也不抛。
if (typeof globalThis.TextDecoder === 'function') {
  const { createRequire } = await import('node:module')
  const nodeRequire = createRequire(import.meta.url)
  let isUtf8 = null
  try {
    isUtf8 = nodeRequire('node:buffer').isUtf8 || null
  } catch {
    isUtf8 = null
  }

  const NativeTextDecoder = globalThis.TextDecoder
  let fatalSupported = true
  try {
    new NativeTextDecoder('utf-8', { fatal: true })
  } catch {
    fatalSupported = false
  }

  const toBytes = (input) => {
    if (input instanceof Uint8Array) return input
    if (input instanceof ArrayBuffer) return new Uint8Array(input)
    if (ArrayBuffer.isView(input)) return new Uint8Array(input.buffer, input.byteOffset, input.byteLength)
    return new Uint8Array(0)
  }

  class CompatTextDecoder {
    constructor(label = 'utf-8', options = {}) {
      const opts = { ...options }
      const wantFatal = opts.fatal === true
      // 自己能兑现 fatal 就不传给底层；底层支持就照旧传下去
      if (!fatalSupported || (wantFatal && isUtf8)) delete opts.fatal

      const normalized = String(label).toLowerCase()
      this.bigEndian = normalized === 'utf-16be' || normalized === 'utf16be'
      this.fatalUtf8 = wantFatal && (normalized === 'utf-8' || normalized === 'utf8') && !!isUtf8
      this.streaming = false
      try {
        this.inner = new NativeTextDecoder(this.bigEndian ? 'utf-16le' : label, opts)
      } catch {
        // gbk / gb18030 / big5 等需要 ICU 的编码：退化成有损 UTF-8
        this.inner = new NativeTextDecoder('utf-8', opts)
      }
      this.encoding = this.inner.encoding
    }

    decode(input, options) {
      if (input === undefined || input === null) return ''
      let bytes = toBytes(input)
      if (this.bigEndian) {
        const swapped = new Uint8Array(bytes.length - (bytes.length % 2))
        for (let i = 0; i + 1 < bytes.length; i += 2) {
          swapped[i] = bytes[i + 1]
          swapped[i + 1] = bytes[i]
        }
        bytes = swapped
      }
      if (this.fatalUtf8 && !isUtf8(bytes)) {
        throw new TypeError('The encoded data was not valid for encoding utf-8')
      }
      return this.inner.decode(bytes, options)
    }
  }

  globalThis.TextDecoder = CompatTextDecoder
  if (!fatalSupported) {
    console.log('[compat] TextDecoder 无 fatal 支持，已注入兼容实现（fatal 语义自实现，GBK 降级为有损 UTF-8）')
  }
}

await import('./app.js')
