window.swaggerSpec = {
  openapi: "3.1.0",
  info: { title: "Java Conferences API", version: "2026", description: "List of upcoming Java conferences." },
  servers: [ { url: "https://javaconferences.org" } ],
  components: { schemas: {"Conference":{"title":"Conference","type":"object","properties":{"cfp":{"nullable":true,"description":"Call-for-papers details, if any.","$ref":"#/components/schemas/CfP"},"coordinates":{"nullable":true,"description":"Geolocated venue coordinates.","$ref":"#/components/schemas/Coordinate"},"date":{"nullable":true,"description":"Human-readable edition dates.","type":"string"},"hybrid":{"nullable":false,"description":"Whether the conference offers a live/remote hybrid format.","type":"boolean"},"link":{"nullable":true,"description":"Official conference website.","type":"string"},"locationName":{"nullable":true,"description":"Human-readable venue city and country.","type":"string"},"name":{"nullable":true,"description":"Conference name.","type":"string"}},"description":"A Java developer conference edition listed on javaconferences.org."},"CfP":{"title":"CfP","type":"object","properties":{"endDate":{"nullable":true,"description":"Closing date of the call for papers (YYYY-MM-DD, empty if unknown).","type":"string"},"link":{"nullable":true,"description":"Call-for-papers submission page.","type":"string"}},"description":"Call-for-papers details for a conference."},"Coordinate":{"title":"Coordinate","type":"object","properties":{"countryCode":{"nullable":true,"description":"ISO 3166-1 alpha-2 country code.","type":"string"},"countryName":{"nullable":true,"description":"Canonical country name.","type":"string"},"lat":{"nullable":false,"description":"Venue latitude.","type":"number"},"lon":{"nullable":false,"description":"Venue longitude.","type":"number"}},"description":"Geolocation of the conference venue, resolved from the city."}} },
  paths: {
    "/api/conferences/latest.json": { get: { summary: "Conferences for the current and next year", operationId: "latest",
      responses: { "200": { description: "OK", content: { "application/json": { schema: { type: "array", items: { $ref: "#/components/schemas/Conference" } } } } } } } },
    "/api/conferences/{year}.json": { get: { summary: "Conferences for a given year", operationId: "yearly",
      parameters: [ { name: "year", in: "path", required: true, schema: { type: "integer" } } ],
      responses: { "200": { description: "OK", content: { "application/json": { schema: { type: "array", items: { $ref: "#/components/schemas/Conference" } } } } } } } },
    "/api/conferences/country/{countryCode}.json": { get: { summary: "Conferences in a given country (uppercased ISO 3166-1 alpha-2 code)", operationId: "byCountry",
      parameters: [ { name: "countryCode", in: "path", required: true, schema: { type: "string", description: "Uppercased ISO 3166-1 alpha-2 country code, e.g. FR, US, DE" } } ],
      responses: { "200": { description: "OK", content: { "application/json": { schema: { type: "array", items: { $ref: "#/components/schemas/Conference" } } } } } } } }
  }
};
