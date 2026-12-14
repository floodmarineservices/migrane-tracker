<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

/**
 * Synced diary records. The phone owns the domain model; the server stores encrypted payloads with
 * enough metadata to order, merge and delete them. Health content never appears in other tables.
 */
return new class extends Migration
{
    public function up(): void
    {
        Schema::create('records', function (Blueprint $table) {
            $table->uuid('id');
            $table->foreignUuid('user_id')->constrained()->cascadeOnDelete();
            $table->string('type', 24); // episode, symptom, exposure, dose, medicine, check_in, day_review, follow_up, preference
            $table->uuid('episode_id')->nullable();
            $table->timestamp('occurred_at')->nullable();
            $table->unsignedBigInteger('revision');
            $table->longText('payload')->nullable(); // encrypted JSON
            $table->boolean('deleted')->default(false);
            $table->uuid('updated_by_device')->nullable();
            $table->timestamps();
            $table->primary(['user_id', 'id']);
            $table->index(['user_id', 'revision']);
            $table->index(['user_id', 'occurred_at']);
        });

        Schema::create('mutation_receipts', function (Blueprint $table) {
            $table->uuid('mutation_id');
            $table->foreignUuid('user_id')->constrained()->cascadeOnDelete();
            $table->string('payload_hash', 64);
            $table->string('status', 16);
            $table->unsignedBigInteger('revision')->nullable();
            $table->timestamps();
            $table->primary(['user_id', 'mutation_id']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('mutation_receipts');
        Schema::dropIfExists('records');
    }
};
