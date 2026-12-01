// Snippets of the Office chapters of the developer guide. Edit them here, not inline.

// tag::office-js-console[]
office.setCell("B2", "=SUM(A1:A10)");
office.defineFunction("DOUBLE", function (x) { return x * 2; });
// end::office-js-console[]
