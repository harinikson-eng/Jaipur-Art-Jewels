const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_EMAIL = "jaipurartjewels@gmail.com";
const KIOSK_EMAIL = "harinikson@gmail.com";
const STAFF_A_EMAIL = "ramesh.karigar@gmail.com";
const STAFF_B_EMAIL = "suresh.polisher@gmail.com";
const UNAUTHORIZED_OLD_ADMIN = "unauthorized.owner@gmail.com";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

const pastDate = (offsetMs = 5000) => new Date(Date.now() - offsetMs);

function adminDb() {
  return testEnv
    .authenticatedContext("admin_uid", {
      email: ADMIN_EMAIL,
      email_verified: true,
    })
    .firestore();
}

function spoofedAdminDb() {
  return testEnv
    .authenticatedContext("spoof_uid", {
      email: ADMIN_EMAIL,
      email_verified: false,
    })
    .firestore();
}

function kioskDb() {
  return testEnv
    .authenticatedContext("kiosk_uid", {
      email: KIOSK_EMAIL,
      email_verified: true,
    })
    .firestore();
}

function staffDb(uid, email) {
  return testEnv
    .authenticatedContext(uid, {
      email,
      email_verified: true,
    })
    .firestore();
}

async function seedEmployee(empId, fullName, email) {
  const now = pastDate(20000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("employees").doc(empId).set({
      employeeId: empId,
      fullName,
      email,
      phone: "9829012345",
      designation: "Karigar",
      joiningDate: "2026-01-10",
      status: "ACTIVE",
      faceEnrolled: true,
      createdAt: now,
      updatedAt: now,
    });
  });
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("employees").get());
  await assertFails(unauth.collection("attendance").get());
  await assertFails(unauth.collection("face_enrollments").get());
  await assertFails(unauth.collection("employee_schedules").get());
  await assertFails(unauth.collection("settings").doc("company").get());
  await assertFails(unauth.collection("kiosk_settings").doc("security").get());
  await assertFails(unauth.collection("audit_logs").get());
});

test("Email spoofing and non-admin emails are rejected from Admin privileges", async () => {
  const spoof = spoofedAdminDb();
  const wrongEmailAdmin = staffDb("other_uid", UNAUTHORIZED_OLD_ADMIN);
  const now = pastDate();
  const empPayload = {
    employeeId: "EMP001",
    fullName: "Ramesh Kumar",
    email: STAFF_A_EMAIL,
    phone: "9829012345",
    designation: "Karigar",
    joiningDate: "2026-01-10",
    status: "ACTIVE",
    faceEnrolled: false,
    createdAt: now,
    updatedAt: now,
  };
  await assertFails(spoof.collection("employees").doc("EMP001").set(empPayload));
  await assertFails(wrongEmailAdmin.collection("employees").doc("EMP001").set(empPayload));
  await assertFails(spoof.collection("audit_logs").get());
  await assertFails(wrongEmailAdmin.collection("audit_logs").get());
});

test("Admin creates & updates employee; rejects ghost shadow fields and hard deletes", async () => {
  const db = adminDb();
  const created = pastDate(10000);

  await assertSucceeds(
    db.collection("employees").doc("EMP001").set({
      employeeId: "EMP001",
      fullName: "Ramesh Kumar",
      email: STAFF_A_EMAIL,
      phone: "9829012345",
      designation: "Karigar",
      joiningDate: "2026-01-10",
      monthlySalary: 28000,
      status: "ACTIVE",
      faceEnrolled: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    db.collection("employees").doc("EMP002").set({
      employeeId: "EMP002",
      fullName: "Ghost Field",
      email: STAFF_B_EMAIL,
      phone: "9829012346",
      designation: "Polisher",
      joiningDate: "2026-01-10",
      status: "ACTIVE",
      faceEnrolled: false,
      isAdmin: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    db.collection("employees").doc("EMP001").update({
      designation: "Senior Karigar",
      faceEnrolled: true,
      updatedAt: pastDate(1000),
    })
  );

  await assertFails(db.collection("employees").doc("EMP001").delete());
});

test("Face enrollments: Admin writes ENROLLED_ACTIVE; Kiosk reads & logs diagnostics only; Staff denied", async () => {
  await seedEmployee("EMP001", "Ramesh Kumar", STAFF_A_EMAIL);
  const now = pastDate(10000);
  const sampleBase64 = "A".repeat(120);

  await assertSucceeds(
    adminDb().collection("face_enrollments").doc("EMP001").set({
      employeeId: "EMP001",
      employeeName: "Ramesh Kumar",
      referencePortraitBase64: sampleBase64,
      consentGiven: true,
      enrollmentStatus: "ENROLLED_ACTIVE",
      enrolledBy: ADMIN_EMAIL,
      lastVerificationStatus: "NEVER_VERIFIED",
      enrolledAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Kiosk can read enrolled face templates across devices
  await assertSucceeds(kioskDb().collection("face_enrollments").get());

  // Kiosk CAN update verification diagnostic telemetry fields ONLY
  await assertSucceeds(
    kioskDb().collection("face_enrollments").doc("EMP001").update({
      lastVerificationStatus: "VERIFIED",
      lastFailureReason: null,
      lastVerifiedAt: pastDate(2000),
      updatedAt: pastDate(2000),
    })
  );

  // Kiosk CANNOT modify enrollmentStatus or biometric template
  await assertFails(
    kioskDb().collection("face_enrollments").doc("EMP001").update({
      enrollmentStatus: "DISABLED",
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    kioskDb().collection("face_enrollments").doc("EMP001").update({
      referencePortraitBase64: "B".repeat(120),
      updatedAt: pastDate(500),
    })
  );

  // Admin can save 192-d local MobileFaceNet embedding & model version
  const validEmbedding192 = Array.from({ length: 192 }, (_, idx) => (idx % 2 === 0 ? 0.05 : -0.05));
  await assertSucceeds(
    adminDb().collection("face_enrollments").doc("EMP001").update({
      localEmbedding: validEmbedding192,
      embeddingModelVersion: "mobilefacenet_v1_192",
      updatedAt: pastDate(600),
    })
  );

  // Reject malformed/wrong-dimension embeddings even from Admin
  await assertFails(
    adminDb().collection("face_enrollments").doc("EMP001").update({
      localEmbedding: [0.1, 0.2, 0.3],
      updatedAt: pastDate(550),
    })
  );

  // Kiosk CANNOT overwrite localEmbedding or embeddingModelVersion
  const tamperedEmbedding192 = validEmbedding192.map((v) => -v);
  await assertFails(
    kioskDb().collection("face_enrollments").doc("EMP001").update({
      localEmbedding: tamperedEmbedding192,
      updatedAt: pastDate(520),
    })
  );
  await assertFails(
    kioskDb().collection("face_enrollments").doc("EMP001").update({
      embeddingModelVersion: "tampered_model_v2",
      updatedAt: pastDate(510),
    })
  );

  // Admin can disable enrollment
  await assertSucceeds(
    adminDb().collection("face_enrollments").doc("EMP001").update({
      enrollmentStatus: "DISABLED",
      updatedAt: pastDate(500),
    })
  );

  // Staff cannot read biometric templates or embeddings
  await assertFails(
    staffDb("staff_a", STAFF_A_EMAIL).collection("face_enrollments").doc("EMP001").get()
  );
  await assertFails(
    staffDb("staff_a", STAFF_A_EMAIL).collection("face_enrollments").get()
  );
});

test("Employee schedules: Admin writes; Kiosk reads all; Staff reads own schedule only", async () => {
  await seedEmployee("EMP001", "Ramesh Kumar", STAFF_A_EMAIL);
  await seedEmployee("EMP002", "Suresh Meena", STAFF_B_EMAIL);
  const now = pastDate(5000);

  const schedulePayload = {
    employeeId: "EMP001",
    employeeEmail: STAFF_A_EMAIL,
    checkInTime: "10:00",
    checkOutTime: "19:00",
    breakDurationMinutes: 60,
    gracePeriodMinutes: 15,
    expectedWorkingMinutes: 480,
    overtimeEnabled: true,
    overnightShift: false,
    weeklySchedule: {
      MONDAY: { working: true, checkInTime: "10:00", checkOutTime: "19:00", breakDurationMinutes: 60, expectedWorkingMinutes: 480, overnightShift: false },
      SUNDAY: { working: false, checkInTime: "10:00", checkOutTime: "19:00", breakDurationMinutes: 0, expectedWorkingMinutes: 0, overnightShift: false },
    },
    weeklyOffDays: ["SUNDAY"],
    effectiveFrom: "2026-12-01",
    updatedBy: ADMIN_EMAIL,
    updatedAt: now,
  };

  await assertSucceeds(
    adminDb().collection("employee_schedules").doc("EMP001").set(schedulePayload)
  );

  // Kiosk can read all schedules for check-in/check-out calculations
  await assertSucceeds(kioskDb().collection("employee_schedules").get());
  await assertFails(
    kioskDb().collection("employee_schedules").doc("EMP001").update({
      expectedWorkingMinutes: 300,
      updatedAt: pastDate(500),
    })
  );

  // Staff A can read own schedule via filtered query or doc get
  const staffA = staffDb("staff_a_uid", STAFF_A_EMAIL);
  const staffB = staffDb("staff_b_uid", STAFF_B_EMAIL);
  await assertSucceeds(
    staffA.collection("employee_schedules").where("employeeEmail", "==", STAFF_A_EMAIL).get()
  );
  await assertSucceeds(staffA.collection("employee_schedules").doc("EMP001").get());

  // Staff A CANNOT edit own schedule; Staff B CANNOT read Staff A's schedule
  await assertFails(
    staffA.collection("employee_schedules").doc("EMP001").update({
      checkInTime: "11:00",
      updatedAt: pastDate(500),
    })
  );
  await assertFails(staffB.collection("employee_schedules").doc("EMP001").get());
  await assertFails(staffB.collection("employee_schedules").get());
});

test("Kiosk Check-In, Check-Out with Overtime/Short-Hours fields, Terminal Lock & Admin Correction", async () => {
  await seedEmployee("EMP001", "Ramesh Kumar", STAFF_A_EMAIL);
  const kiosk = kioskDb();
  const created = pastDate(10000);
  const checkInMs = Date.now() - 3600000 * 10;
  const checkOutMs = Date.now() - 60000;

  // 1. Kiosk Check-In succeeds (PENDING calculation status)
  await assertSucceeds(
    kiosk.collection("attendance").doc("EMP001_2026-12-08").set({
      employeeId: "EMP001",
      employeeName: "Ramesh Kumar",
      employeeEmail: STAFF_A_EMAIL,
      date: "2026-12-08",
      checkInTime: "09:12 AM",
      checkInMillis: checkInMs,
      checkOutMillis: 0,
      workingMinutes: 0,
      expectedWorkingMinutes: 480,
      actualWorkingMinutes: 0,
      overtimeMinutes: 0,
      shortMinutes: 0,
      breakDurationMinutes: 60,
      calculationStatus: "PENDING",
      lateMinutes: 0,
      earlyDepartureMinutes: 0,
      status: "WORKING",
      checkInPhotoId: "photo_in_1",
      manualCorrection: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // 2. Kiosk cannot create a manual correction directly
  await assertFails(
    kiosk.collection("attendance").doc("EMP001_2026-12-07").set({
      employeeId: "EMP001",
      employeeName: "Ramesh Kumar",
      employeeEmail: STAFF_A_EMAIL,
      date: "2026-12-07",
      checkInTime: "09:00 AM",
      checkInMillis: checkInMs,
      checkOutMillis: 0,
      workingMinutes: 0,
      lateMinutes: 0,
      earlyDepartureMinutes: 0,
      status: "PRESENT",
      manualCorrection: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // 3. Kiosk Check-Out transitions WORKING -> PRESENT with FINALIZED overtime breakdown
  await assertSucceeds(
    kiosk.collection("attendance").doc("EMP001_2026-12-08").update({
      checkOutTime: "07:12 PM",
      checkOutMillis: checkOutMs,
      workingMinutes: 540,
      expectedWorkingMinutes: 480,
      actualWorkingMinutes: 540,
      overtimeMinutes: 60,
      shortMinutes: 0,
      breakDurationMinutes: 60,
      calculationStatus: "FINALIZED",
      status: "PRESENT",
      earlyDepartureMinutes: 0,
      checkOutPhotoId: "photo_out_1",
      updatedAt: pastDate(1000),
    })
  );

  // 4. Terminal State Lock: Kiosk CANNOT overwrite completed PRESENT record
  await assertFails(
    kiosk.collection("attendance").doc("EMP001_2026-12-08").update({
      checkOutTime: "08:00 PM",
      checkOutMillis: checkOutMs + 100000,
      workingMinutes: 588,
      status: "PRESENT",
      earlyDepartureMinutes: 0,
      checkOutPhotoId: "photo_out_2",
      updatedAt: pastDate(500),
    })
  );

  // 5. Admin manual correction succeeds with mandatory reason, fails without reason
  await assertFails(
    adminDb().collection("attendance").doc("EMP001_2026-12-08").update({
      workingMinutes: 540,
      manualCorrection: true,
      lastCorrectionReason: "ok",
      updatedAt: pastDate(500),
    })
  );
  await assertSucceeds(
    adminDb().collection("attendance").doc("EMP001_2026-12-08").update({
      workingMinutes: 450,
      actualWorkingMinutes: 450,
      overtimeMinutes: 0,
      shortMinutes: 30,
      calculationStatus: "FINALIZED",
      manualCorrection: true,
      lastCorrectionReason: "Adjusted exit after power outage",
      updatedAt: pastDate(500),
    })
  );
});

test("Staff isolation: own records & UID self-binding succeed; cross-staff & unfiltered queries fail", async () => {
  await seedEmployee("EMP001", "Ramesh Kumar", STAFF_A_EMAIL);
  await seedEmployee("EMP002", "Suresh Meena", STAFF_B_EMAIL);

  const now = pastDate(5000);
  const sampleBase64 = "B".repeat(120);

  await assertSucceeds(
    kioskDb().collection("attendance_photos").doc("photo_a_1").set({
      employeeId: "EMP001",
      employeeName: "Ramesh Kumar",
      employeeEmail: STAFF_A_EMAIL,
      date: "2026-12-08",
      eventType: "IN",
      photoBase64: sampleBase64,
      verificationStatus: "VERIFIED_AI",
      deviceId: "kiosk_tablet_1",
      timestamp: now,
    })
  );

  const staffA = staffDb("staff_a_uid", STAFF_A_EMAIL);
  const staffB = staffDb("staff_b_uid", STAFF_B_EMAIL);

  await assertSucceeds(
    staffA.collection("employees").where("email", "==", STAFF_A_EMAIL).get()
  );
  await assertSucceeds(
    staffA.collection("employees").doc("EMP001").update({
      boundUid: "staff_a_uid",
      updatedAt: pastDate(1000),
    })
  );

  await assertFails(
    staffA.collection("employees").doc("EMP001").update({
      designation: "Manager",
      updatedAt: pastDate(500),
    })
  );

  await assertFails(staffA.collection("employees").get());
  await assertFails(staffA.collection("employees").doc("EMP002").get());

  await assertSucceeds(
    staffA.collection("attendance_photos").where("employeeEmail", "==", STAFF_A_EMAIL).get()
  );
  await assertFails(staffB.collection("attendance_photos").doc("photo_a_1").get());
  await assertFails(staffB.collection("attendance_photos").get());
});

test("Settings, PBKDF2 Kiosk Security isolation, and Rich Immutable Audit Logs", async () => {
  const now = pastDate(5000);

  // Admin writes company settings with defaultBreakMinutes
  await assertSucceeds(
    adminDb().collection("settings").doc("company").set({
      companyName: "Jaipur Art Jewels",
      expectedCheckIn: "09:30",
      expectedCheckOut: "18:30",
      expectedWorkingMinutes: 480,
      defaultBreakMinutes: 60,
      gracePeriodMinutes: 15,
      weeklyHolidays: ["SUNDAY"],
      dayClosingTime: "23:00",
      timezone: "Asia/Kolkata",
      photoRetentionDays: 180,
      updatedAt: now,
    })
  );

  // Admin writes hashed Kiosk password under kiosk_settings/security
  await assertSucceeds(
    adminDb().collection("kiosk_settings").doc("security").set({
      kioskPasswordHash: "H".repeat(44),
      kioskPasswordSalt: "S".repeat(24),
      passwordIterations: 120000,
      passwordConfigured: true,
      kioskStatus: "ACTIVE",
      updatedBy: ADMIN_EMAIL,
      passwordUpdatedAt: now,
    })
  );

  // Staff can read company settings, CANNOT read kiosk_settings/security, Kiosk CANNOT write it
  const staffA = staffDb("staff_a_uid", STAFF_A_EMAIL);
  await assertSucceeds(staffA.collection("settings").doc("company").get());
  await assertFails(staffA.collection("kiosk_settings").doc("security").get());
  await assertFails(
    kioskDb().collection("kiosk_settings").doc("security").update({
      kioskStatus: "DISABLED",
      passwordUpdatedAt: pastDate(500),
    })
  );
  await assertSucceeds(kioskDb().collection("kiosk_settings").doc("security").get());

  // Admin writes rich immutable audit log; cannot modify or delete; Kiosk cannot read
  await assertSucceeds(
    adminDb().collection("audit_logs").doc("log_1").set({
      adminUid: "admin_uid",
      adminEmail: ADMIN_EMAIL,
      action: "KIOSK_PASSWORD_UPDATED",
      employeeId: "SYSTEM",
      previousValue: "Configured: false",
      newValue: "Configured: true (PBKDF2-HMAC-SHA256)",
      reason: "Admin configured office Kiosk exit password",
      timestamp: now,
    })
  );
  await assertFails(
    adminDb().collection("audit_logs").doc("log_1").update({ reason: "Tampered" })
  );
  await assertFails(kioskDb().collection("audit_logs").get());
});

test("Voice & Greetings settings in settings/company and kiosk_settings/metrics role enforcement", async () => {
  const now = pastDate(3000);

  // Admin can persist Voice & Greetings settings inside existing settings/company document
  await assertSucceeds(
    adminDb().collection("settings").doc("company").set({
      companyName: "Jaipur Art Jewels",
      expectedCheckIn: "09:30",
      expectedCheckOut: "18:30",
      expectedWorkingMinutes: 480,
      defaultBreakMinutes: 60,
      gracePeriodMinutes: 15,
      weeklyHolidays: ["SUNDAY"],
      dayClosingTime: "23:00",
      timezone: "Asia/Kolkata",
      photoRetentionDays: 180,
      faceMatchThreshold: 0.62,
      voiceEnabled: true,
      checkInGreetingEnabled: true,
      checkOutGreetingEnabled: true,
      voiceType: "FEMALE_IN",
      selectedVoiceName: "en-in-x-ene-local",
      preferredLanguage: "en-IN",
      speakingRate: 0.95,
      voicePitch: 1.0,
      voiceVolume: 0.9,
      greetingTemplates: {
        checkIn: "Welcome {name} to Jaipur Art Jewels!",
        checkOut: "Goodbye {name}! Total hours {workingHours}.",
      },
      updatedAt: now,
    })
  );

  // Reject invalid voiceType, invalid preferredLanguage, out-of-range voicePitch, or out-of-range faceMatchThreshold
  await assertFails(
    adminDb().collection("settings").doc("company").update({
      voiceType: "INVALID_VOICE",
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    adminDb().collection("settings").doc("company").update({
      preferredLanguage: "xx-YY",
      updatedAt: pastDate(490),
    })
  );
  await assertFails(
    adminDb().collection("settings").doc("company").update({
      voicePitch: 2.5,
      updatedAt: pastDate(480),
    })
  );
  // Office/Kiosk account can read voice settings, CANNOT modify them
  await assertSucceeds(kioskDb().collection("settings").doc("company").get());
  await assertFails(
    kioskDb().collection("settings").doc("company").update({
      voiceEnabled: false,
      updatedAt: pastDate(470),
    })
  );
  await assertFails(
    adminDb().collection("settings").doc("company").update({
      faceMatchThreshold: 0.35,
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    adminDb().collection("settings").doc("company").update({
      faceMatchThreshold: 0.95,
      updatedAt: pastDate(500),
    })
  );
  await assertSucceeds(
    adminDb().collection("settings").doc("company").update({
      faceMatchThreshold: 0.65,
      updatedAt: pastDate(500),
    })
  );

  // Kiosk can write real measured performance & alignment diagnostics to kiosk_settings/metrics
  const metricsPayload = {
    cameraInitMs: 0,
    faceDetectionMs: 18,
    faceAlignmentMs: 6,
    facePreprocessingMs: 8,
    embeddingInferenceMs: 142,
    descriptorGenerationMs: 156,
    referenceLookupMs: 1,
    faceMatchingMs: 2,
    livenessVerificationMs: 620,
    attendanceCommitMs: 280,
    totalVerificationMs: 460,
    averageVerificationMs: 460,
    totalVerifiedScans: 1,
    failedRecognitionCount: 0,
    cachedIndexSize: 12,
    cacheHit: true,
    lastModelUsed: "MobileFaceNet-192 (LiteRT CPU)",
    embeddingDimensions: 192,
    embeddingValid: true,
    embeddingNormalized: true,
    lastSimilarityScore: 0.84,
    lastSecondBestScore: 0.31,
    lastMatchingThreshold: 0.62,
    lastMatchSucceeded: true,
    lastFailureReason: "",
    updatedAt: now,
  };
  await assertSucceeds(
    kioskDb().collection("kiosk_settings").doc("metrics").set(metricsPayload)
  );

  // Admin can read recognition performance diagnostics
  await assertSucceeds(
    adminDb().collection("kiosk_settings").doc("metrics").get()
  );

  // Staff CANNOT read or write kiosk_settings/metrics
  const staffA = staffDb("staff_a_uid", STAFF_A_EMAIL);
  await assertFails(staffA.collection("kiosk_settings").doc("metrics").get());
  await assertFails(staffA.collection("kiosk_settings").doc("metrics").set(metricsPayload));
});


