These Google Books responses are **synthetic**: hand-written from the
documented `volumes` response format, because keyless requests have a
quota of zero and no API key was available when the fixtures were made.
Replace them with recorded responses (`volumes?q=isbn:...&key=...`) once a
key is configured; the expectations in
`spec/test-vectors/lookup-googlebooks.json` should still hold.
