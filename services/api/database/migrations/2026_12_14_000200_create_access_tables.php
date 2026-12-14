<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

/**
 * Free windows, store subscriptions, notification receipts, grants, roles and audit.
 * None of these tables may hold health content.
 */
return new class extends Migration
{
    public function up(): void
    {
        Schema::create('free_windows', function (Blueprint $table) {
            $table->foreignUuid('user_id')->primary()->constrained()->cascadeOnDelete();
            $table->timestamp('first_save_at');
            $table->string('source', 16); // server, provisional
            $table->timestamps();
        });

        Schema::create('store_subscriptions', function (Blueprint $table) {
            $table->id();
            $table->foreignUuid('user_id')->constrained()->cascadeOnDelete();
            $table->string('store', 8); // apple, google
            $table->string('environment', 12); // production, sandbox
            $table->string('product_id');
            $table->string('original_transaction_hash', 64)->unique();
            $table->text('purchase_token')->nullable(); // encrypted
            $table->string('state', 32);
            $table->timestamp('paid_through')->nullable();
            $table->timestamp('next_recheck_at')->nullable();
            $table->timestamps();
        });

        Schema::create('store_notifications', function (Blueprint $table) {
            $table->id();
            $table->string('store', 8);
            $table->string('notification_id')->unique();
            $table->timestamp('processed_at');
            $table->timestamps();
        });

        Schema::create('grants', function (Blueprint $table) {
            $table->uuid('id')->primary();
            $table->foreignUuid('beneficiary_id')->constrained('users')->cascadeOnDelete();
            $table->string('scope', 16); // full, log, download
            $table->timestamp('starts_at');
            $table->timestamp('ends_at')->nullable();
            $table->foreignUuid('issuer_id')->nullable()->constrained('users')->nullOnDelete();
            $table->string('reason', 500);
            $table->string('idempotency_key', 64)->unique();
            $table->timestamp('revoked_at')->nullable();
            $table->foreignUuid('revoked_by')->nullable()->constrained('users')->nullOnDelete();
            $table->timestamps();
        });

        Schema::create('role_assignments', function (Blueprint $table) {
            $table->id();
            $table->foreignUuid('user_id')->constrained()->cascadeOnDelete();
            $table->string('role', 16); // owner, manager
            $table->foreignUuid('assigned_by')->nullable()->constrained('users')->nullOnDelete();
            $table->timestamp('revoked_at')->nullable();
            $table->timestamps();
        });

        Schema::create('audit_events', function (Blueprint $table) {
            $table->id();
            $table->uuid('actor_id')->nullable();
            $table->uuid('target_id')->nullable();
            $table->string('action', 48);
            $table->json('old_state')->nullable();
            $table->json('new_state')->nullable();
            $table->string('reason', 500)->nullable();
            $table->string('request_id', 64)->nullable();
            $table->timestamp('created_at');
        });

        Schema::create('deletion_receipts', function (Blueprint $table) {
            $table->uuid('id')->primary();
            $table->string('user_hash', 64)->index(); // the account row is gone; keep a protected erasure record
            $table->string('status', 16);
            $table->string('idempotency_key', 64)->unique();
            $table->timestamp('requested_at');
            $table->timestamp('completed_at')->nullable();
            $table->timestamps();
        });
    }

    public function down(): void
    {
        foreach (['deletion_receipts', 'audit_events', 'role_assignments', 'grants', 'store_notifications', 'store_subscriptions', 'free_windows'] as $t) {
            Schema::dropIfExists($t);
        }
    }
};
