const notice = document.querySelector("#notice");
const reports = document.querySelector("#reports");

function add(parent, type, text, style) {
  const element = document.createElement(type);
  element.textContent = text;
  if (style) element.className = style;
  parent.append(element);
  return element;
}

function render(item) {
  const article = add(reports, "article", "");
  add(article, "p", item.status + " · " + item.modelName + " · Captured " +
    new Date(item.capturedAt).toLocaleDateString(), "metadata");
  add(article, "h3", item.alertName + " · " + item.serviceName);
  add(article, "p", item.analysis.summary);
  if (item.analysis.probableRootCause) {
    add(article, "p", "Hypothesis: " + item.analysis.probableRootCause);
  }
  const details = add(article, "details", "");
  add(details, "summary", "Evidence and suggested actions");
  const evidence = add(details, "ul", "");
  for (const clue of item.citedEvidence) {
    add(evidence, "li", clue.id + " · " + clue.kind + " · " + clue.text);
  }
  for (const action of item.analysis.suggestedRemediation) add(details, "p", action);
}

fetch("/incidents.json")
  .then(response => {
    if (!response.ok) throw new Error("Report feed unavailable");
    return response.json();
  })
  .then(items => {
    notice.textContent = items.length ? "" : "Reports will appear here after the local demos are verified.";
    items.forEach(render);
  })
  .catch(() => { notice.textContent = "Reports could not be loaded. Try refreshing the page."; });
