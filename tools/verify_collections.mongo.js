// verify_collections.mongo.js  --  READ-ONLY Mongo collection-name check
// ============================================================================
//  !!!  NEVER RUN THIS AGAINST PRODUCTION  !!!
// ----------------------------------------------------------------------------
//  Purpose
//    AppConstants.java marks three collection names "VERIFY vs DB" because the
//    Node/Mongoose model name pluralizes ambiguously and the Java port hard-codes
//    one spelling. This script prints which of those names actually exist on the
//    database it is pointed at, so a human can confirm Java is reading the right
//    collection. It ONLY calls db.getCollectionNames() and a read-only count --
//    it never creates, writes, drops, or indexes anything.
//
//  The three VERIFY collections (src/main/java/.../config/AppConstants.java):
//    - categories_musics   (line 34, CATEGORIES_MUSIC)  model 'categories_music'
//    - cms                 (line 46, CMS)               model 'cms'
//    - notifications       (line 88, NOTIFICATIONS)     model 'notifications'
//                          NOTE: a typo'd sibling 'notificationns'
//                          (line 98, NOTIFICATION_RECORDS) is what support writes
//                          actually use -- so both are probed below.
//
//  Usage (mongosh, against a TEST / disposable database ONLY):
//    1. Confirm you are NOT on production, then opt in:
//         # bash
//         TARGET_IS_NOT_PRODUCTION=yes mongosh "<test-connection-string>/<dbname>" tools/verify_collections.mongo.js
//         # PowerShell
//         $env:TARGET_IS_NOT_PRODUCTION="yes"; mongosh "<test-conn>/<dbname>" tools/verify_collections.mongo.js
//    Without TARGET_IS_NOT_PRODUCTION=yes the script refuses and touches nothing.
//    Do not pass a connection string that contains production credentials.
// ============================================================================

(function () {
  "use strict";

  // --- safety gate: refuse unless the operator explicitly confirms non-prod ---
  var confirmed = (typeof process !== "undefined" &&
                   process.env &&
                   process.env.TARGET_IS_NOT_PRODUCTION === "yes");
  if (!confirmed) {
    print("");
    print("REFUSING TO RUN. This script is READ-ONLY but must never touch production.");
    print("Set TARGET_IS_NOT_PRODUCTION=yes in the environment to confirm the target");
    print("is a TEST / disposable database, then re-run. Nothing was queried.");
    print("");
    if (typeof quit === "function") { quit(2); }
    return;
  }

  // VERIFY collections from AppConstants. For each, the candidates to probe are
  // the hard-coded Java name plus the other plausible Mongoose pluralization(s).
  var groups = [
    { label: "CATEGORIES_MUSIC (AppConstants:34)", javaName: "categories_musics",
      candidates: ["categories_musics", "categories_music"] },
    { label: "CMS (AppConstants:46)",              javaName: "cms",
      candidates: ["cms", "cmses"] },
    { label: "NOTIFICATIONS (AppConstants:88)",    javaName: "notifications",
      candidates: ["notifications", "notificationns"] } // notificationns = NOTIFICATION_RECORDS typo sibling
  ];

  print("=== VERIFY collection check (READ-ONLY) ===");
  print("Database: " + db.getName());
  try {
    var hello = db.hello ? db.hello() : db.isMaster();
    if (hello && hello.me) { print("Server node: " + hello.me); } // host:port only, no credentials
  } catch (e) {
    print("Server node: (unavailable: " + e + ")");
  }
  print("");

  // Single read-only listing; membership tested in memory.
  var present = {};
  db.getCollectionNames().forEach(function (n) { present[n] = true; });

  function countOf(name) {
    try {
      // estimatedDocumentCount() reads collection metadata only (no scan, no write).
      return db.getCollection(name).estimatedDocumentCount();
    } catch (e) {
      return "?(" + e + ")";
    }
  }

  groups.forEach(function (g) {
    print("- " + g.label);
    print("    Java hard-codes: '" + g.javaName + "'  ->  " +
          (present[g.javaName] ? "EXISTS" : "MISSING"));
    g.candidates.forEach(function (c) {
      var mark = present[c] ? "EXISTS " : "MISSING";
      var extra = present[c] ? ("  (docs ~ " + countOf(c) + ")") : "";
      var star = (c === g.javaName) ? "  <- Java uses this" : "";
      print("      [" + mark + "] " + c + extra + star);
    });
    if (!present[g.javaName]) {
      print("      WARNING: the name Java reads does NOT exist here -- verify which candidate above is correct.");
    }
    print("");
  });

  print("Done. READ-ONLY: no collection was created, written, dropped, or indexed.");
})();
