import type { Metadata } from "next";
import "./globals.css";

export const metadata: Metadata = {
  title: "HaulBox | Open-Source Warehouse, Fleet & Parcel Hub",
  description:
    "Cloud-native inbound/outbound trailer tracking, Temporal cross-docking, and real-time customer shipment visibility.",
};

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en" className="dark">
      <body className="min-h-screen antialiased">{children}</body>
    </html>
  );
}
