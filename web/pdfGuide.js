// Zero-dependency PDF 1.4 generator for May Bidet Ba? Filtered PDF Field Guide
// Produces a valid, multi-page landscape A4 PDF that works offline in the Web PWA.

const PAGE_W = 841.89; // A4 landscape width (pt)
const PAGE_H = 595.28; // A4 landscape height (pt)
const MARGIN = 32;
const USABLE_W = PAGE_W - MARGIN * 2;
const FOOTER_Y = 20;
const BOTTOM_LIMIT = 40;

const COL_WEIGHTS = [2.2, 1.5, 2.2, 1.4, 0.9, 1.2, 1.4, 1.2];
const WEIGHT_SUM = COL_WEIGHTS.reduce((a, b) => a + b, 0);
const COL_WIDTHS = COL_WEIGHTS.map((w) => (w / WEIGHT_SUM) * USABLE_W);
const HEADERS = [
  "Venue",
  "City / Region",
  "Wing / Floor / Landmark",
  "Bidet",
  "Fee",
  "Amenities",
  "Score / Badge",
  "Status"
];

function toPdfAscii(value) {
  return String(value ?? "")
    .normalize("NFKD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/[\u2014\u2013]/g, "-")
    .replace(/[\u2022\u00B7]/g, "|")
    .replace(/[\u2018\u2019]/g, "'")
    .replace(/[\u201C\u201D]/g, '"')
    .replace(/[^\x20-\x7E]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

function pdfEscape(str) {
  return toPdfAscii(str)
    .replace(/\\/g, "\\\\")
    .replace(/\(/g, "\\(")
    .replace(/\)/g, "\\)");
}

function wrapText(text, maxWidthPt, fontSize) {
  const clean = toPdfAscii(text);
  if (!clean) return [""];
  // Conservative average Helvetica glyph width (~0.52 * fontSize)
  const maxChars = Math.max(6, Math.floor((maxWidthPt - 8) / (fontSize * 0.52)));
  const words = clean.split(" ");
  const lines = [];
  let current = "";

  for (const word of words) {
    if (!current) {
      if (word.length <= maxChars) {
        current = word;
      } else {
        for (let i = 0; i < word.length; i += maxChars) {
          lines.push(word.slice(i, i + maxChars));
        }
      }
    } else if (current.length + 1 + word.length <= maxChars) {
      current += " " + word;
    } else {
      lines.push(current);
      if (word.length <= maxChars) {
        current = word;
      } else {
        current = "";
        for (let i = 0; i < word.length; i += maxChars) {
          const chunk = word.slice(i, i + maxChars);
          if (i + maxChars >= word.length) current = chunk;
          else lines.push(chunk);
        }
      }
    }
  }
  if (current) lines.push(current);
  return lines.length ? lines : [""];
}

function formatBidet(status) {
  return {
    WORKING: "Working Bidet",
    WEAK_PRESSURE: "Weak Pressure",
    PAY_LOUNGE_ONLY: "Pay Lounge",
    BROKEN: "Broken Bidet",
    NONE: "No Bidet"
  }[status] || "-";
}

function formatStatus(status) {
  return {
    VERIFIED: "Verified",
    PENDING: "Pending",
    NEEDS_RECHECK: "Needs Recheck",
    ARCHIVED: "Archived"
  }[status] || (status ? String(status) : "Verified");
}

function formatRow(r) {
  const cityRegion = [r.city, r.province].filter(Boolean).join(", ");
  const wing = r.building_wing ? `${r.building_wing} | ` : "";
  const location = r.floor_level
    ? `${wing}${r.floor_level}${r.landmark_hint ? ` (${r.landmark_hint})` : ""}`
    : (r.location_detail || r.landmark_hint || "-");

  const feeNum = Number(r.fee_php || 0);
  const fee = feeNum <= 0 ? "Free" : `PHP ${Math.round(feeNum)}`;

  const amenitiesList = [];
  if (r.is_pwd_accessible) amenitiesList.push("PWD");
  if (r.has_tissue) amenitiesList.push("Tissue");
  if (r.has_soap) amenitiesList.push("Soap");
  if (r.has_aircon) amenitiesList.push("AC");
  const amenities = amenitiesList.length ? amenitiesList.join(" ") : "-";

  const metrics = r._metrics || { weighted: 0, badge: "Unrated", count: 0 };
  const score = metrics.count > 0 || metrics.weighted > 0
    ? `${Number(metrics.weighted).toFixed(2)} (${metrics.badge || "Rated"})`
    : "0.00 (Unrated)";

  return [
    r.venue_name || "-",
    cityRegion || "-",
    location,
    formatBidet(r.bidet_status),
    fee,
    amenities,
    score,
    formatStatus(r.verification_status)
  ];
}

function drawText(ops, x, y, text, fontKey, fontSize, rgb) {
  ops.push(`${rgb} rg`);
  ops.push(`BT /${fontKey} ${fontSize} Tf 1 0 0 1 ${x.toFixed(2)} ${y.toFixed(2)} Tm (${pdfEscape(text)}) Tj ET`);
}

function drawRect(ops, x, y, w, h, fillRgb, strokeRgb = null) {
  ops.push("q");
  if (fillRgb) ops.push(`${fillRgb} rg`);
  if (strokeRgb) {
    ops.push(`${strokeRgb} RG`);
    ops.push("0.5 w");
  }
  const op = fillRgb && strokeRgb ? "B" : fillRgb ? "f" : "S";
  ops.push(`${x.toFixed(2)} ${y.toFixed(2)} ${w.toFixed(2)} ${h.toFixed(2)} re ${op}`);
  ops.push("Q");
}

function drawTableHeader(ops, topY) {
  const headerH = 22;
  const bottomY = topY - headerH;
  let x = MARGIN;
  for (let i = 0; i < HEADERS.length; i++) {
    drawRect(ops, x, bottomY, COL_WIDTHS[i], headerH, "0.059 0.463 0.431", "0.045 0.37 0.34");
    drawText(ops, x + 5, bottomY + 7.5, HEADERS[i], "F2", 8.5, "1 1 1");
    x += COL_WIDTHS[i];
  }
  return bottomY;
}

function formatGeneratedTimestamp(date = new Date()) {
  const pad = (n) => String(n).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

export function buildRestroomGuidePdfBytes(restrooms, filterSummary = "All Restrooms", generatedAt = new Date()) {
  const list = Array.isArray(restrooms) ? restrooms : [];
  const metaText = `Generated: ${formatGeneratedTimestamp(generatedAt)}  |  Filter: ${filterSummary || "All Restrooms"}  |  Total Entries: ${list.length}`;

  const pageStreams = [];
  let ops = [];
  let cursorY = PAGE_H - MARGIN;

  const startFirstPage = () => {
    ops = [];
    cursorY = PAGE_H - MARGIN;
    drawText(
      ops,
      MARGIN,
      cursorY - 14,
      "May Bidet Ba? : Check Before You Sit - Regional & Highway Field Guide",
      "F2",
      15,
      "0.059 0.463 0.431"
    );
    cursorY -= 26;
    drawText(ops, MARGIN, cursorY - 6, metaText, "F1", 9, "0.33 0.37 0.42");
    cursorY -= 18;
    cursorY = drawTableHeader(ops, cursorY);
  };

  const startContinuationPage = () => {
    pageStreams.push(ops);
    ops = [];
    cursorY = PAGE_H - MARGIN;
    drawText(
      ops,
      MARGIN,
      cursorY - 10,
      "May Bidet Ba? - Filtered Field Guide (continued)",
      "F2",
      11,
      "0.059 0.463 0.431"
    );
    cursorY -= 20;
    cursorY = drawTableHeader(ops, cursorY);
  };

  startFirstPage();

  const cellFontSize = 8;
  const lineHeight = 10.5;
  const padY = 5;

  if (list.length === 0) {
    const rowH = 26;
    const bottomY = cursorY - rowH;
    drawRect(ops, MARGIN, bottomY, USABLE_W, rowH, "0.97 0.98 0.98", "0.84 0.88 0.90");
    drawText(ops, MARGIN + 10, bottomY + 9, "No restrooms matched the selected filters.", "F1", 9, "0.33 0.37 0.42");
  } else {
    let alt = false;
    for (const r of list) {
      const cells = formatRow(r);
      const wrapped = cells.map((txt, idx) => wrapText(txt, COL_WIDTHS[idx], cellFontSize));
      const maxLines = Math.max(...wrapped.map((lines) => lines.length));
      const rowH = Math.max(19, maxLines * lineHeight + padY * 2);

      if (cursorY - rowH < BOTTOM_LIMIT) {
        startContinuationPage();
      }

      const bottomY = cursorY - rowH;
      const fillRgb = alt ? "0.957 0.973 0.973" : "1 1 1";
      alt = !alt;

      let x = MARGIN;
      for (let i = 0; i < cells.length; i++) {
        drawRect(ops, x, bottomY, COL_WIDTHS[i], rowH, fillRgb, "0.85 0.89 0.90");
        const lines = wrapped[i];
        let textY = cursorY - padY - cellFontSize;
        for (const line of lines) {
          drawText(ops, x + 4.5, textY, line, i === 0 ? "F2" : "F1", cellFontSize, "0.08 0.11 0.16");
          textY -= lineHeight;
        }
        x += COL_WIDTHS[i];
      }
      cursorY = bottomY;
    }
  }

  pageStreams.push(ops);

  // Add page numbers to every page
  const totalPages = pageStreams.length;
  for (let p = 0; p < totalPages; p++) {
    drawText(
      pageStreams[p],
      MARGIN,
      FOOTER_Y,
      `May Bidet Ba? : Check Before You Sit Web PWA  |  Page ${p + 1} of ${totalPages}`,
      "F1",
      8,
      "0.45 0.50 0.55"
    );
  }

  return assemblePdfDocument(pageStreams);
}

function assemblePdfDocument(pageStreams) {
  const encoder = new TextEncoder();
  const chunks = [];
  let byteOffset = 0;
  const offsets = [0]; // object 0 is free

  const pushStr = (s) => {
    const bytes = encoder.encode(s);
    chunks.push(bytes);
    byteOffset += bytes.length;
  };

  pushStr("%PDF-1.4\n%\xE2\xE3\xCF\xD3\n");

  const pageCount = pageStreams.length;
  const firstPageObjId = 5;
  const pageObjIds = [];
  for (let i = 0; i < pageCount; i++) {
    pageObjIds.push(firstPageObjId + i * 2);
  }

  const writeObj = (id, body) => {
    offsets[id] = byteOffset;
    pushStr(`${id} 0 obj\n${body}\nendobj\n`);
  };

  writeObj(1, "<< /Type /Catalog /Pages 2 0 R >>");
  writeObj(2, `<< /Type /Pages /Kids [${pageObjIds.map((id) => `${id} 0 R`).join(" ")}] /Count ${pageCount} >>`);
  writeObj(3, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>");
  writeObj(4, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>");

  for (let i = 0; i < pageCount; i++) {
    const pageId = firstPageObjId + i * 2;
    const contentId = pageId + 1;
    const streamBody = pageStreams[i].join("\n") + "\n";
    const streamLen = encoder.encode(streamBody).length;

    writeObj(
      pageId,
      `<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${PAGE_W} ${PAGE_H}] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents ${contentId} 0 R >>`
    );
    writeObj(contentId, `<< /Length ${streamLen} >>\nstream\n${streamBody}endstream`);
  }

  const totalObjs = firstPageObjId + pageCount * 2;
  const xrefOffset = byteOffset;
  pushStr(`xref\n0 ${totalObjs}\n`);
  pushStr("0000000000 65535 f \n");
  for (let id = 1; id < totalObjs; id++) {
    pushStr(`${String(offsets[id]).padStart(10, "0")} 00000 n \n`);
  }
  pushStr(`trailer\n<< /Size ${totalObjs} /Root 1 0 R >>\nstartxref\n${xrefOffset}\n%%EOF\n`);

  const out = new Uint8Array(byteOffset);
  let pos = 0;
  for (const chunk of chunks) {
    out.set(chunk, pos);
    pos += chunk.length;
  }
  return out;
}

export function downloadRestroomGuidePdf(restrooms, filterSummary, filename = "maybidetba_guide.pdf") {
  const safeName = filename.toLowerCase().endsWith(".pdf") ? filename : `${filename}.pdf`;
  const pdfBytes = buildRestroomGuidePdfBytes(restrooms, filterSummary);

  // Native Android APK WebView bridge saves directly to device Downloads/
  if (typeof window !== "undefined" && window.MayBidetBaAndroid?.savePdfBase64) {
    let binary = "";
    const chunkSize = 0x8000;
    for (let i = 0; i < pdfBytes.length; i += chunkSize) {
      binary += String.fromCharCode(...pdfBytes.subarray(i, i + chunkSize));
    }
    window.MayBidetBaAndroid.savePdfBase64(btoa(binary), safeName);
    return pdfBytes.length;
  }

  const blob = new Blob([pdfBytes], { type: "application/pdf" });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = safeName;
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10000);
  return pdfBytes.length;
}
