"use client";

import { Navbar } from "@/components/navbar";
import { Footer } from "@/components/footer";
import { GITHUB_URL } from "@/lib/site";

// Keep in step with PRIVACY.md at the root of the repository.
const UPDATED = "December 10, 2026";

function Section({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <section className="space-y-3">
      <h2 className="text-xl sm:text-2xl font-bold tracking-tight">{title}</h2>
      <div className="space-y-3 text-base leading-relaxed text-on-surface-variant">{children}</div>
    </section>
  );
}

export default function Privacy() {
  return (
    <main className="min-h-screen bg-surface-container-low text-on-surface transition-colors duration-300 overflow-x-hidden">
      <Navbar />
      <div className="pt-24 sm:pt-32 pb-20 px-6">
        <article className="max-w-3xl mx-auto space-y-12">
          <header className="space-y-4">
            <h1 className="text-4xl sm:text-6xl font-extrabold tracking-tighter">
              Privacy <span className="text-primary italic">Policy</span>
            </h1>
            <p className="text-sm text-on-surface-variant font-medium">Last updated {UPDATED}</p>
            <p className="text-lg leading-relaxed text-on-surface-variant">
              Money Map collects no personal data. There are no user accounts, no cloud sync, no ads, no analytics, and
              no crash reporters, and Money Map has no servers of its own.
            </p>
          </header>

          <Section title="What stays on your device">
            <p>
              Everything you enter or import into Money Map — purchases, refunds, subscriptions, salary &amp; income
              entries, borrows &amp; lends (with settlement history and monthly interest rules), bank/personal loans and
              EMI schedules, categories and budgets, payment methods, receipt pictures, settings, and search history — is
              stored exclusively in private storage on your phone and nowhere else.
            </p>
            <p>
              Backups (`.mibudgetdata`) and spreadsheet exports (Excel `.xlsx`, CSV, and QIF) are created locally via
              Android&apos;s system file picker and kept wherever you choose. Receipts, statements, spreadsheets, and
              payment texts are processed locally on your device, including by ML Kit (with usage reporting removed) and
              optional on-device Gemini Nano on supported phones.
            </p>
          </Section>

          <Section title="Network connections Money Map makes">
            <p>Money Map goes online only for these optional tasks, sending no personal or financial data:</p>
            <ul className="list-disc pl-6 space-y-2">
              <li>
                <strong>Update checks</strong> (GitHub, api.github.com): checks{" "}
                <a className="text-primary hover:underline" href={GITHUB_URL} target="_blank" rel="noopener noreferrer">
                  {GITHUB_URL}
                </a>{" "}
                for a newer version when the app opens (at most every 12 hours) or when you tap Check for Updates, and
                downloads an update only if you choose to install it.
              </li>
              <li>
                <strong>Currency rates</strong> (Frankfurter, api.frankfurter.dev): only if you enable the optional daily
                update pack in Settings → Tools.
              </li>
            </ul>
            <p>
              ML Kit&apos;s usage reporting is turned off, so text recognition sends nothing. These services receive your IP
              address and standard web request headers under their own privacy policies.
            </p>
          </Section>

          <Section title="Permissions">
            <ul className="list-disc pl-6 space-y-2">
              <li><strong>Notifications</strong>: requested only when you turn on renewal reminders, used solely for local reminders.</li>
              <li><strong>SMS (read only)</strong>: optional and off by default. Requested only when you turn on Settings → Payment Texts or open From Messages. Money Map reads messages locally for your chosen period to suggest bank/UPI purchases; other messages are ignored and never stored or transmitted.</li>
              <li><strong>Camera</strong>: used through Android&apos;s system camera picker when scanning a receipt; Money Map never accesses the camera in the background.</li>
              <li><strong>Internet</strong>: used only for the optional connections above.</li>
              <li><strong>Install packages</strong>: lets Android install an update you explicitly chose to download.</li>
            </ul>
          </Section>

          <Section title="Children">
            <p>Money Map isn&apos;t directed at children and collects no personal data from anyone.</p>
          </Section>

          <Section title="Changes and contact">
            <p>
              Updates to this policy are published alongside the source code on{" "}
              <a className="text-primary hover:underline" href={`${GITHUB_URL}/issues`} target="_blank" rel="noopener noreferrer">GitHub</a>.
              Settings › About › Report a Bug and Suggest a Feature open a pre-filled form in your browser; Money Map
              sends nothing unless you choose to submit it.
            </p>
          </Section>
        </article>
      </div>
      <Footer />
    </main>
  );
}
