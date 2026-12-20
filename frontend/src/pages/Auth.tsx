import { useState } from "react";
import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import { z } from "zod";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Link } from "react-router-dom";
import { ArrowRight, ShieldCheck } from "lucide-react";
import { api, post } from "../api/client";
import { Notice } from "../components/Common";
import type { Profile } from "../types";

const schema = z.object({
  email: z.email().max(254),
  password: z.string().min(1).max(64),
  businessName: z.string().max(200),
});
type Fields = z.infer<typeof schema>;
export default function Auth() {
  const [registering, setRegistering] = useState(false);
  const cache = useQueryClient();
  const form = useForm<Fields>({
    resolver: zodResolver(schema),
    defaultValues: { email: "", password: "", businessName: "" },
  });
  const mutation = useMutation({
    mutationFn: async (fields: Fields) => {
      if (registering) {
        if (!fields.businessName.trim())
          throw new Error("Enter a business name.");
        if (
          fields.password.length < 12 ||
          new TextEncoder().encode(fields.password).length > 72
        )
          throw new Error(
            "Use 12–64 characters, at most 72 UTF-8 bytes, for your password.",
          );
        await api("/auth/register", post(fields));
      }
      return api<Profile>(
        "/auth/login",
        post({ email: fields.email, password: fields.password }),
      );
    },
    onSuccess: (profile) => {
      cache.removeQueries({ predicate: (query) => query.queryKey[0] !== "me" });
      cache.setQueryData(["me"], profile);
    },
  });
  return (
    <div className="auth-page">
      <section className="auth-story">
        <Link className="brand" to="/foundation">
          <ShieldCheck size={28} /> Paytm <b>करो</b>
        </Link>
        <div>
          <span className="eyebrow">SIMULATED PAYMENT INFRASTRUCTURE</span>
          <h1>
            Every payment.
            <br />
            An explainable outcome.
          </h1>
          <p>
            Create synthetic orders, follow provider decisions and inspect the
            payment lifecycle from one merchant workspace.
          </p>
        </div>
        <small>No real money. No banking credentials.</small>
      </section>
      <section className="auth-form">
        <div className="form-heading">
          <span className="eyebrow">MERCHANT WORKSPACE</span>
          <h2>
            {registering ? "Create your merchant account" : "Welcome back"}
          </h2>
          <p>
            {registering
              ? "Use a synthetic business and a unique project password."
              : "Sign in to manage your simulated payments."}
          </p>
        </div>
        <form onSubmit={form.handleSubmit((fields) => mutation.mutate(fields))}>
          {registering && (
            <label>
              Business name
              <input
                autoComplete="organization"
                {...form.register("businessName")}
                required
                maxLength={200}
              />
            </label>
          )}
          <label>
            Email address
            <input
              type="email"
              autoComplete="username"
              {...form.register("email")}
              required
              maxLength={254}
            />
          </label>
          <label>
            Password
            <input
              type="password"
              autoComplete={registering ? "new-password" : "current-password"}
              {...form.register("password")}
              required
              minLength={registering ? 12 : 1}
              maxLength={64}
            />
          </label>
          {Object.entries(form.formState.errors).map(([name, error]) => (
            <p className="field-error" key={name}>
              {error.message}
            </p>
          ))}
          <Notice error={mutation.error} />
          <button className="primary full" disabled={mutation.isPending}>
            {mutation.isPending
              ? "Please wait…"
              : registering
                ? "Create account and sign in"
                : "Sign in"}
            <ArrowRight size={16} />
          </button>
        </form>
        <p className="auth-switch">
          {registering ? "Already have an account?" : "New to Paytm Karo?"}{" "}
          <button
            onClick={() => {
              setRegistering(!registering);
              mutation.reset();
            }}
          >
            {registering ? "Sign in" : "Create an account"}
          </button>
        </p>
        <p className="small muted">
          <Link to="/money-demo">Explore money home →</Link><br />
          <a href="/demo">Explore the AI demo →</a>
          <br />
          Sessions use HttpOnly cookies. Only synthetic payment instruments are
          supported.
        </p>
      </section>
    </div>
  );
}
