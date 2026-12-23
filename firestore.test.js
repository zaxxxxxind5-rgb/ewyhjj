import { readFileSync } from 'node:fs';
import { test, before, after, beforeEach } from 'node:test';
import {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} from '@firebase/rules-unit-testing';
import { doc, getDoc, setDoc, deleteDoc, collection, getDocs, serverTimestamp } from 'firebase/firestore';

const PROJECT_ID = 'gen-lang-client-0955009432';
const RULES = readFileSync('firestore.rules', 'utf8');

let testEnv;

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: { rules: RULES },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  await testEnv.clearFirestore();
});

test('unauthenticated read and write are denied', async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(getDoc(doc(db, 'users/alice')));
  await assertFails(setDoc(doc(db, 'users/alice'), {
    uid: 'alice', email: 'a@example.com', displayName: 'Alice', updatedAt: serverTimestamp()
  }));
});

test('owner can create, read, list notes and custom agents', async () => {
  const db = testEnv.authenticatedContext('alice').firestore();
  await assertSucceeds(setDoc(doc(db, 'users/alice'), {
    uid: 'alice', email: 'alice@example.com', displayName: 'Alice',
    createdAt: serverTimestamp(), updatedAt: serverTimestamp()
  }));
  await assertSucceeds(setDoc(doc(db, 'users/alice/notes/note_1'), {
    ownerId: 'alice', syncId: 'note_1', title: 'Hello', content: 'World',
    tag: 'General', isPinned: false, clientUpdatedAt: 1000, updatedAt: serverTimestamp()
  }));
  await assertSucceeds(getDocs(collection(db, 'users/alice/notes')));
  await assertSucceeds(setDoc(doc(db, 'users/alice/custom_agents/agent_1'), {
    ownerId: 'alice', syncId: 'agent_1', name: 'Study Helper',
    description: 'Helps study', role: 'Tutor', toolsCsv: 'notes,research',
    preferredProviderId: 'firebase_gemini', allowMemoryAccess: true,
    allowTaskExecution: false, isEnabled: true, clientUpdatedAt: 1000, updatedAt: serverTimestamp()
  }));
});

test('cross-user access is denied', async () => {
  const alice = testEnv.authenticatedContext('alice').firestore();
  const bob = testEnv.authenticatedContext('bob').firestore();
  await assertSucceeds(setDoc(doc(alice, 'users/alice/notes/note_1'), {
    ownerId: 'alice', syncId: 'note_1', title: 'Private', content: 'Secret',
    tag: 'General', isPinned: false, clientUpdatedAt: 1000, updatedAt: serverTimestamp()
  }));
  await assertFails(getDoc(doc(bob, 'users/alice/notes/note_1')));
  await assertFails(getDocs(collection(bob, 'users/alice/notes')));
  await assertFails(deleteDoc(doc(bob, 'users/alice/notes/note_1')));
});

test('sensitive memories are rejected from cloud upload', async () => {
  const alice = testEnv.authenticatedContext('alice').firestore();
  await assertFails(setDoc(doc(alice, 'users/alice/memories/mem_1'), {
    ownerId: 'alice', syncId: 'mem_1', category: 'secret', keyLabel: 'Bank PIN',
    valuePayload: '1234', isSensitive: true, userApproved: true,
    clientUpdatedAt: 1000, updatedAt: serverTimestamp()
  }));
});

test('owner can write orchestration runs and voice profile metadata while other users are denied', async () => {
  const alice = testEnv.authenticatedContext('alice').firestore();
  const bob = testEnv.authenticatedContext('bob').firestore();
  await assertSucceeds(setDoc(doc(alice, 'users/alice/orchestration_runs/plan_1'), {
    ownerId: 'alice', planId: 'plan_1', objective: 'Draft Android screen',
    complexity: 'MULTI_STEP', overallStatus: 'COMPLETED', usedDirectPath: false,
    verificationSummary: 'Verified locally', finalDeliverable: 'Complete summary',
    clientUpdatedAt: 1000, updatedAt: serverTimestamp()
  }));
  await assertFails(getDoc(doc(bob, 'users/alice/orchestration_runs/plan_1')));
  await assertFails(deleteDoc(doc(bob, 'users/alice/orchestration_runs/plan_1')));

  await assertSucceeds(setDoc(doc(alice, 'users/alice/voice_profiles/vp_1'), {
    ownerId: 'alice', profileId: 'vp_1', name: 'Studio Voice',
    providerId: 'elevenlabs_ivc', providerVoiceId: 'voice_abc123',
    languageHint: 'multilingual', sampleDurationMs: 25000, sampleFormat: 'wav',
    isVerified: true, clientUpdatedAt: 1000, updatedAt: serverTimestamp()
  }));
  await assertFails(getDoc(doc(bob, 'users/alice/voice_profiles/vp_1')));
  await assertFails(setDoc(doc(bob, 'users/alice/voice_profiles/vp_1'), {
    ownerId: 'alice', profileId: 'vp_1', name: 'Tampered',
    providerId: 'elevenlabs_ivc', providerVoiceId: 'bad',
    languageHint: 'en', sampleDurationMs: 10000, sampleFormat: 'wav',
    isVerified: false, clientUpdatedAt: 2000, updatedAt: serverTimestamp()
  }));
});

