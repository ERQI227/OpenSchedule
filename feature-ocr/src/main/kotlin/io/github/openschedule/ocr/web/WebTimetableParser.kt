package io.github.openschedule.ocr.web

import io.github.openschedule.ocr.layout.ScheduleTableReconstructor
import io.github.openschedule.ocr.provider.NormalizedBox
import io.github.openschedule.ocr.provider.OcrRuntimeConfig
import io.github.openschedule.ocr.provider.RecognizedGridCell
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 教务系统网页课表（WebView DOM / 本地 HTML 文件）通用解析器：
 * 接收前端 JS 遍历主文档与同源 iframe 提取出的标准化表格单元格 JSON，
 * 直接复用 [ScheduleTableReconstructor.reconstructFromGridCells] 还原课程，100% 无 OCR 错字。
 */
object WebTimetableParser {

    @Serializable
    data class ExtractedCell(
        val dayOfWeek: Int,
        val startNode: Int,
        val endNode: Int,
        val text: String
    )

    @Serializable
    data class ExtractedTablePayload(
        val cells: List<ExtractedCell> = emptyList(),
        val footerText: String = "",
        val pageTitle: String = "",
        val error: String? = null
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /** 注入到教务 WebView 中的通用课表 DOM 抓取脚本（兼容正方/强智/青果/树维及通用 HTML 课表，支持 iframe） */
    val DOM_EXTRACTION_JS: String = """
        (function() {
          try {
            var dayMap = [
              { d: 1, keys: ['星期一', '周一', '礼拜一', 'Monday', 'Mon'] },
              { d: 2, keys: ['星期二', '周二', '礼拜二', 'Tuesday', 'Tue'] },
              { d: 3, keys: ['星期三', '周三', '礼拜三', 'Wednesday', 'Wed'] },
              { d: 4, keys: ['星期四', '周四', '礼拜四', 'Thursday', 'Thu'] },
              { d: 5, keys: ['星期五', '周五', '礼拜五', 'Friday', 'Fri'] },
              { d: 6, keys: ['星期六', '周六', '礼拜六', 'Saturday', 'Sat'] },
              { d: 7, keys: ['星期日', '星期天', '周日', '周天', 'Sunday', 'Sun'] }
            ];
            var cnBigSection = { '一': [1,2], '二': [3,4], '三': [5,6], '四': [7,8], '五': [9,10], '六': [11,12], '七': [13,14] };

            function matchDay(txt) {
              var s = (txt || '').replace(/\s+/g, '');
              for (var i = 0; i < dayMap.length; i++) {
                for (var j = 0; j < dayMap[i].keys.length; j++) {
                  if (s.indexOf(dayMap[i].keys[j]) >= 0) return dayMap[i].d;
                }
              }
              return 0;
            }

            function cleanCellText(td) {
              var clone = td.cloneNode(true);
              var brs = clone.querySelectorAll('br');
              for (var i = 0; i < brs.length; i++) {
                brs[i].parentNode.replaceChild(document.createTextNode('\n'), brs[i]);
              }
              var blocks = clone.querySelectorAll('p, div, li, tr, font, span');
              for (var j = 0; j < blocks.length; j++) {
                var tag = blocks[j].tagName ? blocks[j].tagName.toLowerCase() : '';
                var sep = (tag === 'span' || tag === 'font') ? ' ' : '\n';
                blocks[j].appendChild(document.createTextNode(sep));
              }
              return (clone.innerText || clone.textContent || '')
                .replace(/\r\n/g, '\n')
                .replace(/[ \t]{2,}/g, ' ')
                .replace(/[ \t]+\n/g, '\n')
                .replace(/\n[ \t]+/g, '\n')
                .replace(/\n{2,}/g, '\n')
                .trim();
            }

            function collectDocs(win, acc) {
              try {
                if (win && win.document) acc.push(win.document);
                var frames = win.frames || [];
                for (var i = 0; i < frames.length; i++) {
                  collectDocs(frames[i], acc);
                }
              } catch (e) {}
            }

            function parseSectionFromRowHeader(txt, fallbackRowIdx, isBigSection) {
              // 先剥离行头附带的上课时刻段（如 08:05-09:40 / 08：05~09：40），避免将 05-09 误判为第 5~9 节
              var s = (txt || '')
                .replace(/\d{1,2}\s*[:：]\s*\d{2}\s*[-~～—至到]\s*\d{1,2}\s*[:：]\s*\d{2}/g, '')
                .replace(/\d{1,2}\s*[:：]\s*\d{2}/g, '')
                .replace(/\s+/g, '');
              var range = s.match(/(\d{1,2})\s*[-~～]\s*(\d{1,2})/);
              if (range) {
                var a = parseInt(range[1], 10), b = parseInt(range[2], 10);
                if (a >= 1 && b >= a && b <= 20) return [a, b];
              }
              var single = s.match(/^第?(\d{1,2})节?$/);
              if (single) {
                var n = parseInt(single[1], 10);
                if (n >= 1 && n <= 20) return [n, n];
              }
              var cn = s.replace(/^第/, '').replace(/大?节$/, '');
              if (cnBigSection[cn]) return cnBigSection[cn];
              return isBigSection ? [fallbackRowIdx * 2 + 1, fallbackRowIdx * 2 + 2] : [fallbackRowIdx + 1, fallbackRowIdx + 1];
            }

            var docs = [];
            collectDocs(window, docs);
            var bestCells = [];
            var bestFooter = '';
            var bestScore = 0;

            for (var dIdx = 0; dIdx < docs.length; dIdx++) {
              var doc = docs[dIdx];
              var tables = doc.querySelectorAll('table');
              for (var tIdx = 0; tIdx < tables.length; tIdx++) {
                var table = tables[tIdx];
                var rows = table.rows;
                if (!rows || rows.length < 4) continue;

                // 展开 rowSpan / colSpan 到二维逻辑矩阵
                var matrix = [];
                for (var r = 0; r < rows.length; r++) {
                  if (!matrix[r]) matrix[r] = [];
                  var colCursor = 0;
                  var trCells = rows[r].cells;
                  for (var c = 0; c < trCells.length; c++) {
                    while (matrix[r][colCursor]) colCursor++;
                    var cell = trCells[c];
                    var rs = Math.max(1, cell.rowSpan || 1);
                    var cs = Math.max(1, cell.colSpan || 1);
                    var txt = cleanCellText(cell);
                    for (var dr = 0; dr < rs; dr++) {
                      if (!matrix[r + dr]) matrix[r + dr] = [];
                      for (var dc = 0; dc < cs; dc++) {
                        matrix[r + dr][colCursor + dc] = {
                          text: (dr === 0 && dc === 0) ? txt : '',
                          rowSpan: rs,
                          colSpan: cs,
                          isOrigin: (dr === 0 && dc === 0)
                        };
                      }
                    }
                    colCursor += cs;
                  }
                }

                // 查找星期表头行
                var headerRow = -1;
                var dayColMap = {};
                var dayCount = 0;
                for (var r2 = 0; r2 < Math.min(4, matrix.length); r2++) {
                  var tmpMap = {};
                  var cnt = 0;
                  var rowArr = matrix[r2] || [];
                  for (var c2 = 0; c2 < rowArr.length; c2++) {
                    var item = rowArr[c2];
                    if (!item || !item.isOrigin) continue;
                    var dm = matchDay(item.text);
                    if (dm > 0 && !tmpMap[c2]) {
                      tmpMap[c2] = dm;
                      cnt++;
                    }
                  }
                  if (cnt >= 5) {
                    headerRow = r2;
                    dayColMap = tmpMap;
                    dayCount = cnt;
                    break;
                  }
                }
                if (headerRow < 0 || dayCount < 5) continue;

                var bodyRowCount = matrix.length - headerRow - 1;
                var isBigSection = bodyRowCount >= 4 && bodyRowCount <= 7;
                var cells = [];
                var firstDayCol = Math.min.apply(null, Object.keys(dayColMap).map(Number));

                for (var br = headerRow + 1; br < matrix.length; br++) {
                  var rowItems = matrix[br] || [];
                  var headerHint = '';
                  for (var hc = 0; hc < firstDayCol; hc++) {
                    if (rowItems[hc] && rowItems[hc].text) {
                      headerHint += ' ' + rowItems[hc].text;
                    }
                  }
                  var nodeRange = parseSectionFromRowHeader(headerHint, br - headerRow - 1, isBigSection);

                  for (var colKey in dayColMap) {
                    var cNum = parseInt(colKey, 10);
                    var cellObj = rowItems[cNum];
                    if (!cellObj || !cellObj.isOrigin || !cellObj.text || cellObj.text.length < 2) continue;
                    if (/^(上午|下午|晚上|午休|节次|时间|星期)/.test(cellObj.text)) continue;
                    var spanRows = cellObj.rowSpan || 1;
                    var sNode = nodeRange[0];
                    var eNode = spanRows > 1 ? Math.max(nodeRange[1], sNode + (isBigSection ? spanRows * 2 - 1 : spanRows - 1)) : nodeRange[1];
                    cells.push({
                      dayOfWeek: dayColMap[colKey],
                      startNode: sNode,
                      endNode: eNode,
                      text: cellObj.text
                    });
                  }
                }

                if (cells.length > bestScore) {
                  bestScore = cells.length;
                  bestCells = cells;
                  bestFooter = (doc.body ? (doc.body.innerText || '') : '').slice(-1200);
                }
              }
            }

            return JSON.stringify({
              cells: bestCells,
              footerText: bestFooter,
              pageTitle: document.title || '',
              error: bestCells.length === 0 ? '当前页面未找到包含星期表头的课程表，请先进入“个人课表”页面后再点提取' : null
            });
          } catch (err) {
            return JSON.stringify({ cells: [], error: '页面解析异常：' + String(err) });
          }
        })();
    """.trimIndent()

    /** 解析 WebView evaluateJavascript 返回的 JSON 字符串并重建为标准草稿列表 */
    fun parseFromDomJson(
        rawJsResult: String,
        config: OcrRuntimeConfig = OcrRuntimeConfig()
    ): Result<ScheduleTableReconstructor.ReconstructionResult> {
        val unwrapped = unwrapJsStringLiteral(rawJsResult)
        if (unwrapped.isBlank() || unwrapped == "null") {
            return Result.failure(IllegalArgumentException("未能读取到网页内容，请确认页面已加载完成"))
        }
        val payload = runCatching {
            json.decodeFromString<ExtractedTablePayload>(unwrapped)
        }.getOrElse {
            return Result.failure(IllegalArgumentException("网页课表数据解析失败：${it.message}"))
        }

        if (!payload.error.isNullOrBlank() && payload.cells.isEmpty()) {
            return Result.failure(IllegalStateException(payload.error))
        }
        if (payload.cells.isEmpty()) {
            return Result.failure(IllegalStateException("当前页面未检测到有效课程格子，请进入完整周课表页面后重试"))
        }

        val gridCells = payload.cells.map { c ->
            RecognizedGridCell(
                dayOfWeek = c.dayOfWeek.coerceIn(1, 7),
                startNode = c.startNode.coerceIn(1, config.maxNodesPerDay),
                endNode = c.endNode.coerceIn(c.startNode.coerceIn(1, config.maxNodesPerDay), config.maxNodesPerDay),
                text = c.text,
                box = NormalizedBox(0f, 0f, 1f, 1f),
                confidence = 1.0f
            )
        }

        val reconstructed = ScheduleTableReconstructor.reconstructFromGridCells(
            cells = gridCells,
            footerText = payload.footerText,
            config = config
        )
        return if (reconstructed.drafts.isEmpty()) {
            Result.failure(IllegalStateException("提取到 ${gridCells.size} 个表格单元格，但未能解析出有效课程信息"))
        } else {
            Result.success(reconstructed)
        }
    }

    /** 解除 WebView.evaluateJavascript 返回的双重 JSON 字符串转义 */
    internal fun unwrapJsStringLiteral(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"") && trimmed.length >= 2) {
            return runCatching { json.decodeFromString<String>(trimmed) }.getOrElse { trimmed }
        }
        return trimmed
    }
}
