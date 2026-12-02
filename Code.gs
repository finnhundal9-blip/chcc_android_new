// Deploy as Web app: Execute as Me; access Anyone. Use ONLY a sheet with public offer data.
// Set SHEET_ID to the Google Sheet ID and TAB to the worksheet name.
const SHEET_ID = '1s9bsZXwuNBbFadj5A6xkvCVgvQIfM93ZRdsX8RapFkE';
const TAB = 'Goods';
function doGet(e) {
  if (e && e.parameter && e.parameter.type === "news") return readNews();
  const sheet = SpreadsheetApp.openById(SHEET_ID).getSheetByName(TAB);
  if (!sheet) throw new Error('Sheet tab not found: ' + TAB);
  const rows = sheet.getDataRange().getValues();
  const columns = rows.shift().map(String);
  const result = rows.map(row => Object.fromEntries(columns.map((key,i)=>[key,row[i]])))
    .filter(row => row.Aktiv === true || String(row.Aktiv).toLowerCase() === 'true')
    .map(row => ({Produkt:String(row.Produkt||''),Beskrivelse:String(row.Beskrivelse||''),Pris:Number(row.Pris)||0,BildeUrl:String(row.BildeUrl||''),Gruppe:String(row.Gruppe||''),Aktiv:true}));
  return ContentService.createTextOutput(JSON.stringify(result)).setMimeType(ContentService.MimeType.JSON);
}

function readNews() {
  const book = SpreadsheetApp.openById(SHEET_ID);
  const sheet = book.getSheetByName('News');
  if (!sheet) throw new Error('Sheet tab not found: News');
  const rows = sheet.getDataRange().getValues();
  const columns = rows.shift().map(x => String(x).trim());
  const active = x => x === true || String(x).trim().toLowerCase() === 'true';
  const date = x => {
    if (x instanceof Date) return Utilities.formatDate(x, book.getSpreadsheetTimeZone(), 'yyyy-MM-dd');
    const s = String(x || '').trim();
    const m = s.match(/^(\d{1,2})\.(\d{1,2})\.(\d{4})$/);
    return m ? m[3] + '-' + m[2].padStart(2,'0') + '-' + m[1].padStart(2,'0') : s;
  };
  const result = rows.map(row => Object.fromEntries(columns.map((key,i) => [key,row[i]])))
    .filter(row => active(row.Aktiv) && String(row.ID ?? '').trim() && String(row.Tittel || '').trim())
    .map(row => ({ID:String(row.ID).trim(), Dato:date(row.Dato), Tittel:String(row.Tittel||''), Korttekst:String(row.Korttekst||''), Innhold:String(row.Innhold||''), BildeUrl:String(row.BildeUrl||''), Kategori:String(row.Kategori||''), Aktiv:true, Prioritert:active(row.Prioritert)}))
    .sort((a,b) => Number(b.Prioritert)-Number(a.Prioritert) || b.Dato.localeCompare(a.Dato));
  return ContentService.createTextOutput(JSON.stringify(result)).setMimeType(ContentService.MimeType.JSON);
}
