const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_retailer";
const BOB_UID = "bob_retailer";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: { rules, host: emulatorHost, port: emulatorPort },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write any Dukan collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("products").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("products").doc("p1").set({
    name: "Sugar",
    category: "Grocery",
    unit: "kg",
    purchasePrice: 38,
    sellingPrice: 44,
    mrp: 45,
    gstPercent: 5,
    stockQty: 50,
    minStock: 10,
    damagedQty: 0,
    publishedOnline: true,
    createdAt: now,
    updatedAt: now,
  }));
});

test("Owner can create, update, list, and delete products with strict schema", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const products = aliceDb.collection("users").doc(ALICE_UID).collection("products");

  await assertSucceeds(products.doc("prod_1").set({
    name: "Aashirvaad Atta 5kg",
    sku: "8901725123456",
    category: "Atta & Rice",
    brand: "Aashirvaad",
    variant: "5kg",
    unit: "pkt",
    purchasePrice: 210,
    sellingPrice: 245,
    mrp: 260,
    gstPercent: 5,
    stockQty: 24,
    minStock: 8,
    damagedQty: 0,
    batchNo: "B2026A",
    expiryDate: "2027-06-30",
    supplierId: "sup_1",
    supplierName: "Sharma Wholesale",
    priceHistory: ["2026-12-22|Buy 210|Sell 245"],
    publishedOnline: true,
    createdAt: created,
    updatedAt: created,
  }));

  await assertSucceeds(products.get());
  await assertSucceeds(products.doc("prod_1").update({
    stockQty: 20,
    sellingPrice: 250,
    updatedAt: new Date(Date.now() - 1000),
  }));

  // Reject ghost field & id field & createdAt mutation
  await assertFails(products.doc("prod_1").update({
    createdAt: new Date(Date.now() - 500),
    updatedAt: new Date(Date.now() - 500),
  }));
  await assertFails(products.doc("prod_2").set({
    id: "prod_2",
    name: "Bad",
    category: "Grocery",
    unit: "pcs",
    purchasePrice: 10,
    sellingPrice: 15,
    mrp: 15,
    gstPercent: 0,
    stockQty: 1,
    minStock: 1,
    damagedQty: 0,
    publishedOnline: false,
    createdAt: created,
    updatedAt: created,
  }));
  await assertFails(products.doc("prod_3").set({
    name: "Future Timestamp",
    category: "Grocery",
    unit: "pcs",
    purchasePrice: 10,
    sellingPrice: 15,
    mrp: 15,
    gstPercent: 0,
    stockQty: 1,
    minStock: 1,
    damagedQty: 0,
    publishedOnline: false,
    createdAt: new Date(Date.now() + 60000),
    updatedAt: new Date(Date.now() + 60000),
  }));
});

test("Cross-user isolation blocks Bob from reading or modifying Alice's shop", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const now = new Date(Date.now() - 10000);
    await ctx.firestore().collection("users").doc(ALICE_UID).collection("customers").doc("c1").set({
      name: "Ramesh Kumar",
      phone: "9876543210",
      groupName: "VIP",
      discountPercent: 5,
      totalPurchased: 12000,
      udhaarBalance: 850,
      loyaltyPoints: 120,
      createdAt: now,
      updatedAt: now,
    });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("customers").doc("c1").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("customers").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("customers").doc("c1").update({
    udhaarBalance: 0,
    updatedAt: new Date(Date.now() - 500),
  }));
});

test("Owner can create bills, ledger, suppliers, purchase orders, expenses, staff, settings", async () => {
  const db = testEnv.authenticatedContext(ALICE_UID).firestore();
  const root = db.collection("users").doc(ALICE_UID);
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(root.collection("bills").doc("bill_1").set({
    billNumber: "INV-1001",
    customerId: "c1",
    customerName: "Walk-in",
    paymentMode: "UPI",
    status: "COMPLETED",
    subtotal: 245,
    discount: 0,
    taxAmount: 12.25,
    totalAmount: 257.25,
    paidAmount: 257.25,
    dueAmount: 0,
    totalCost: 210,
    grossProfit: 35,
    itemCount: 1,
    itemsSummary: ["prod_1|Aashirvaad Atta 5kg|1|245|210|5"],
    createdAt: now,
    updatedAt: now,
  }));

  await assertSucceeds(root.collection("ledger").doc("led_1").set({
    customerId: "c1",
    customerName: "Ramesh Kumar",
    entryType: "PAYMENT",
    amount: 500,
    paymentMode: "UPI",
    note: "Received via GPay",
    createdAt: now,
    updatedAt: now,
  }));
  // Ledger entries are immutable
  await assertFails(root.collection("ledger").doc("led_1").update({
    amount: 100,
    updatedAt: new Date(Date.now() - 500),
  }));

  await assertSucceeds(root.collection("suppliers").doc("sup_1").set({
    name: "Sharma Wholesale",
    phone: "9811112222",
    category: "FMCG",
    outstandingBalance: 4200,
    createdAt: now,
    updatedAt: now,
  }));

  await assertSucceeds(root.collection("purchase_orders").doc("po_1").set({
    poNumber: "PO-2001",
    supplierId: "sup_1",
    supplierName: "Sharma Wholesale",
    status: "ORDERED",
    totalAmount: 2100,
    paidAmount: 0,
    dueAmount: 2100,
    itemCount: 10,
    itemsSummary: ["prod_1|Aashirvaad Atta 5kg|10|210"],
    createdAt: now,
    updatedAt: now,
  }));

  await assertSucceeds(root.collection("expenses").doc("exp_1").set({
    title: "Electricity Bill",
    category: "ELECTRICITY",
    amount: 1850,
    paymentMode: "UPI",
    createdAt: now,
    updatedAt: now,
  }));

  await assertSucceeds(root.collection("staff").doc("st_1").set({
    name: "Suresh Verma",
    phone: "9899990000",
    role: "CASHIER",
    permissions: "POS,KHATA",
    attendanceStatus: "PRESENT",
    monthlySalary: 14000,
    salesTotal: 45200,
    createdAt: now,
    updatedAt: now,
  }));

  await assertSucceeds(root.collection("settings").doc("shop_profile").set({
    shopName: "Gupta Kirana Store",
    ownerName: "Rajesh Gupta",
    phone: "9876543210",
    upiId: "guptakirana@upi",
    printerWidth: "58mm",
    reminderTemplate: "Namaste {customer}, {amount} pending at {shop}.{upi}",
    createdAt: now,
    updatedAt: now,
  }));

  await assertSucceeds(root.collection("customers").doc("c_rem").set({
    name: "Mohan Lal",
    phone: "9876501234",
    groupName: "REGULAR",
    discountPercent: 0,
    totalPurchased: 2500,
    udhaarBalance: 1200,
    loyaltyPoints: 25,
    autoReminderEnabled: true,
    dueDateMillis: Date.now() + 7 * 86400000,
    duePeriodDays: 7,
    lastAutoReminderAtMillis: 0,
    reminderMessageTemplate: "",
    createdAt: now,
    updatedAt: now,
  }));

  await assertSucceeds(root.collection("ledger").doc("led_due").set({
    customerId: "c_rem",
    customerName: "Mohan Lal",
    entryType: "UDHAAR",
    amount: 1200,
    paymentMode: "CREDIT",
    note: "Monthly ration",
    dueDays: 7,
    createdAt: now,
    updatedAt: now,
  }));

  await assertSucceeds(root.collection("reminder_logs").doc("rem_1").set({
    customerId: "c_rem",
    customerName: "Mohan Lal",
    phone: "9876501234",
    amount: 1200,
    channel: "SMS",
    status: "SENT",
    message: "Namaste Mohan Lal, pending udhaar ₹1,200 at Gupta Kirana Store.",
    createdAt: now,
    updatedAt: now,
  }));

  // Reminder logs are immutable and reject invalid channels
  await assertFails(root.collection("reminder_logs").doc("rem_1").update({
    status: "FAILED",
    updatedAt: new Date(Date.now() - 500),
  }));
  await assertFails(root.collection("reminder_logs").doc("rem_2").set({
    customerId: "c_rem",
    customerName: "Mohan Lal",
    phone: "9876501234",
    amount: 1200,
    channel: "EMAIL",
    status: "SENT",
    message: "Invalid channel",
    createdAt: now,
    updatedAt: now,
  }));

  // Cross-user isolation on reminder_logs
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("reminder_logs").get());
});

test("Verified Udhaar acknowledgements and disputes enforce owner isolation, immutability, and no deletes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const root = aliceDb.collection("users").doc(ALICE_UID);
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(root.collection("udhaar_acknowledgements").doc("ack_1").set({
    billId: "bill_1",
    billNumber: "INV-1001",
    billVersion: 1,
    customerId: "c1",
    customerName: "Ramesh Kumar",
    customerPhone: "9876543210",
    status: "VERIFIED",
    ackMethod: "DIGITAL_SIGNATURE",
    itemsSnapshotJson: "[{\"name\":\"Atta\",\"qty\":2,\"lineTotal\":480}]",
    subtotal: 480,
    discountAmount: 0,
    taxAmount: 0,
    totalBillAmount: 480,
    paidAtBillTime: 0,
    previousOutstandingBalance: 200,
    newCreditAmount: 480,
    consentStatement: "Confirmed items and credit.",
    signatureRelativePath: "signatures/sig_abc.png",
    signatureSha256: "deadbeef1234",
    customerAckAtMillis: Date.now() - 1500,
    shopkeeperUid: ALICE_UID,
    shopkeeperEmail: "alice@example.com",
    shopkeeperConfirmedAtMillis: Date.now() - 1400,
    supersedesAckId: "",
    supersededByAckId: "",
    supersededReason: "",
    receiptNumber: "ACK-INV-1001-V1",
    notes: "",
    idempotencyKey: "idem_ack_1",
    createdAt: now,
    updatedAt: now,
  }));

  // Superseding status transition is allowed
  await assertSucceeds(root.collection("udhaar_acknowledgements").doc("ack_1").update({
    status: "SUPERSEDED",
    supersededByAckId: "ack_2",
    supersededReason: "Qty adjusted",
    updatedAt: new Date(Date.now() - 500),
  }));

  // Tampering with immutable financial snapshot or deleting is rejected
  await assertFails(root.collection("udhaar_acknowledgements").doc("ack_1").update({
    newCreditAmount: 9999,
    updatedAt: new Date(Date.now() - 300),
  }));
  await assertFails(root.collection("udhaar_acknowledgements").doc("ack_1").delete());

  await assertSucceeds(root.collection("udhaar_disputes").doc("disp_1").set({
    ackId: "ack_1",
    billId: "bill_1",
    billNumber: "INV-1001",
    billVersion: 1,
    customerId: "c1",
    customerName: "Ramesh Kumar",
    category: "QUANTITY_DISPUTE",
    status: "OPEN",
    description: "Customer says 1 bag returned",
    resolutionNotes: "",
    openedAtMillis: Date.now() - 1000,
    resolvedAtMillis: 0,
    idempotencyKey: "idem_disp_1",
    createdAt: now,
    updatedAt: now,
  }));

  await assertSucceeds(root.collection("udhaar_disputes").doc("disp_1").update({
    status: "RESOLVED",
    resolutionNotes: "Verified manually",
    resolvedAtMillis: Date.now() - 500,
    updatedAt: new Date(Date.now() - 400),
  }));

  await assertFails(root.collection("udhaar_disputes").doc("disp_1").update({
    description: "Tampered",
    updatedAt: new Date(Date.now() - 300),
  }));
  await assertFails(root.collection("udhaar_disputes").doc("disp_1").delete());

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("udhaar_acknowledgements").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("udhaar_disputes").get());
});
