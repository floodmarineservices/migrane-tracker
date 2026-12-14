<?php

namespace Tests\Feature;

use App\Models\AuditEvent;
use App\Models\StoreSubscription;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Str;
use Tests\Concerns;
use Tests\TestCase;

/** Brief B04 and B05. */
class AdminTest extends TestCase
{
    use Concerns, RefreshDatabase;

    private function grant(array $admin, array $target, array $body = [], ?string $key = null)
    {
        return $this->as($admin)->withHeaders(['Idempotency-Key' => $key ?? (string) Str::uuid()])
            ->postJson('/v1/admin/grants', ['account_id' => $target['user']->id, 'reason' => 'Beta tester'] + $body);
    }

    public function test_standard_user_cannot_reach_admin(): void
    {
        $u = $this->account();
        $this->as($u)->getJson('/v1/admin/overview')->assertStatus(403);
        $this->as($u)->postJson('/v1/admin/lookup', ['support_id' => $u['user']->support_id])->assertStatus(403);
    }

    public function test_grant_needs_step_up_is_idempotent_and_only_touches_its_recipient(): void
    {
        $mgr = $this->account();
        $this->role($mgr, 'manager');
        $target = $this->account();
        $other = $this->account();
        $this->grant($mgr, $target)->assertStatus(401)->assertJsonPath('error', 'step_up_required');

        $this->stepUp($mgr);
        $found = $this->as($mgr)->postJson('/v1/admin/lookup', ['support_id' => $target['user']->support_id])->assertOk()->json();
        $this->assertArrayNotHasKey('changes', $found);
        $this->assertStringContainsString('•', $found['masked_email']);

        $key = (string) Str::uuid();
        $this->grant($mgr, $target, [], $key)->assertStatus(201)->assertJsonPath('access_after.download_pdf', true);
        $this->grant($mgr, $target, [], $key)->assertOk()->assertJsonPath('duplicate', true);
        $this->assertSame(1, \App\Models\Grant::count());
        $this->as($target)->getJson('/v1/access')->assertJsonPath('source', 'complimentary')->assertJsonPath('benefits.download_csv', true);
        $this->as($other)->getJson('/v1/access')->assertJsonPath('benefits.download_csv', false);

        $id = \App\Models\Grant::first()->id;
        $this->as($mgr)->postJson("/v1/admin/grants/$id/revoke", ['reason' => 'Ended'])->assertOk()->assertJsonPath('access_after.download_csv', false);
        $this->assertTrue(AuditEvent::where('action', 'grant.revoked')->exists());
    }

    public function test_scopes_and_paid_user_keeps_independent_access(): void
    {
        $owner = $this->account();
        $this->role($owner, 'owner');
        $this->stepUp($owner);
        $reports = $this->account();
        $this->grant($owner, $reports, ['scope' => 'download'])->assertStatus(201);
        $this->as($reports)->getJson('/v1/access')->assertJsonPath('benefits.download_pdf', true);

        $paid = $this->account();
        StoreSubscription::create(['user_id' => $paid['user']->id, 'store' => 'apple', 'environment' => 'sandbox', 'product_id' => 'p',
            'original_transaction_hash' => hash('sha256', 'x'), 'state' => 'active', 'paid_through' => now()->addMonth()]);
        $this->grant($owner, $paid)->assertStatus(201)->assertJsonPath('warning', 'store_subscription_active_not_cancelled');
        $id = \App\Models\Grant::where('beneficiary_id', $paid['user']->id)->value('id');
        $this->as($owner)->postJson("/v1/admin/grants/$id/revoke", ['reason' => 'Test'])->assertJsonPath('access_after.download_pdf', true);
    }

    public function test_roles_managers_cannot_appoint_and_final_owner_is_kept(): void
    {
        $owner = $this->account();
        $this->role($owner, 'owner');
        $mgr = $this->account();
        $this->role($mgr, 'manager');
        $this->stepUp($mgr);
        $this->stepUp($owner);
        $newbie = $this->account();

        $this->as($mgr)->postJson('/v1/admin/roles', ['account_id' => $newbie['user']->id, 'reason' => 'help'])->assertStatus(403);
        $this->as($mgr)->getJson('/v1/admin/audit')->assertStatus(403);
        $this->as($owner)->postJson('/v1/admin/roles', ['account_id' => $newbie['user']->id, 'reason' => 'help'])->assertStatus(201);

        $ownerRole = \App\Models\RoleAssignment::where('role', 'owner')->value('id');
        $this->as($owner)->postJson("/v1/admin/roles/$ownerRole/remove", ['reason' => 'tidy up'])->assertStatus(409)->assertJsonPath('error', 'final_owner');

        // Revoke the manager while their screen is open: the next operation fails.
        $mgrRole = \App\Models\RoleAssignment::where('user_id', $mgr['user']->id)->value('id');
        $this->as($owner)->postJson("/v1/admin/roles/$mgrRole/remove", ['reason' => 'left'])->assertNoContent();
        $this->as($mgr)->getJson('/v1/admin/overview')->assertStatus(403);

        $this->as($owner)->getJson('/v1/admin/audit')->assertOk()->assertJsonFragment(['action' => 'role.removed']);
        $this->expectException(\LogicException::class);
        AuditEvent::first()->delete();
    }

    public function test_overview_has_counts_only(): void
    {
        $owner = $this->account();
        $this->role($owner, 'owner');
        $body = $this->as($owner)->getJson('/v1/admin/overview')->assertOk()->json();
        $this->assertSame(['registered', 'free', 'expired', 'paid', 'complimentary', 'failed_subscription_checks', 'grants_expiring_14d', 'sync_backlog', 'failed_jobs'], array_keys($body));
    }
}
