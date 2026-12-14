<?php

namespace Tests\Feature;

use App\Models\Device;
use App\Services\TokenService;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Str;
use Tests\Concerns;
use Tests\TestCase;

class SyncTest extends TestCase
{
    use Concerns, RefreshDatabase;

    public function test_retry_is_duplicate_and_reused_id_with_new_payload_is_rejected(): void
    {
        $a = $this->account();
        $m = $this->mutation('symptom', ['code' => 'neck_stiffness']);
        $this->push($a, $m)->assertOk()->assertJsonPath('results.0.status', 'accepted');
        $this->push($a, $m)->assertJsonPath('results.0.status', 'duplicate');
        $this->push($a, ['payload' => ['code' => 'nausea']] + $m)->assertJsonPath('results.0.error', 'mutation_id_reused');
        $this->assertSame(1, \DB::table('records')->count());
    }

    public function test_stale_edit_conflicts_and_never_revives_a_delete(): void
    {
        $a = $this->account();
        $m = $this->mutation('episode', ['kind' => 'migraine']);
        $rev = $this->push($a, $m)->json('results.0.revision');
        $del = $this->mutation('episode', [], ['entity_id' => $m['entity_id'], 'operation' => 'delete', 'base_revision' => $rev]);
        $this->push($a, $del)->assertJsonPath('results.0.status', 'accepted');
        $stale = $this->mutation('episode', ['kind' => 'headache'], ['entity_id' => $m['entity_id'], 'base_revision' => $rev]);
        $this->push($a, $stale)->assertJsonPath('results.0.status', 'conflict')->assertJsonPath('results.0.server.deleted', true);
    }

    public function test_pull_pages_and_cursor_is_account_scoped(): void
    {
        $a = $this->account();
        $b = $this->account();
        $this->push($a, ...array_map(fn () => $this->mutation('symptom', ['code' => 'yawning']), range(1, 5)));
        $p1 = $this->as($a)->getJson('/v1/sync/pull?limit=3')->assertOk()->json();
        $this->assertCount(3, $p1['changes']);
        $this->assertTrue($p1['has_more']);
        $this->assertSame('yawning', $p1['changes'][0]['payload']['code']);
        $p2 = $this->as($a)->getJson('/v1/sync/pull?limit=3&cursor='.urlencode($p1['next_cursor']))->json();
        $this->assertCount(2, $p2['changes']);
        $this->assertFalse($p2['has_more']);
        // B sees nothing of A, even with A's cursor.
        $this->assertSame([], $this->as($b)->getJson('/v1/sync/pull')->json('changes'));
        $this->as($b)->getJson('/v1/sync/pull?cursor='.urlencode($p1['next_cursor']))->assertStatus(410);
        // Payloads are encrypted at rest.
        $this->assertStringNotContainsString('yawning', (string) \DB::table('records')->value('payload'));
    }

    /** Brief section 23 minimum demonstration: two phones converge on one episode and one symptom. */
    public function test_two_phones_converge(): void
    {
        $phoneA = $this->account();
        $user = $phoneA['user'];
        $phoneB = ['user' => $user] + app(TokenService::class)->issue($user, Device::create(['user_id' => $user->id, 'platform' => 'android']));

        $symptom = $this->mutation('symptom', ['code' => 'neck_stiffness'], ['occurred_at' => '2026-11-03T07:10:00Z']);
        $episode = $this->mutation('episode', ['kind' => 'migraine', 'status' => 'active'], ['occurred_at' => '2026-11-03T09:45:00Z']);
        $epRev = $this->push($phoneB, $episode)->json('results.0.revision');
        $this->push($phoneB, $this->mutation('episode', ['kind' => 'migraine', 'status' => 'ended', 'ended_at' => '2026-11-03T14:15:00Z'],
            ['entity_id' => $episode['entity_id'], 'base_revision' => $epRev]))->assertJsonPath('results.0.status', 'accepted');

        // Phone A was offline; it reconnects twice (the second is a retry of the same batch).
        $first = $this->push($phoneA, $symptom)->json('results.0');
        $this->push($phoneA, $symptom)->assertJsonPath('results.0.status', 'duplicate');
        $this->push($phoneA, $this->mutation('symptom', ['code' => 'neck_stiffness'], [
            'entity_id' => $symptom['entity_id'], 'base_revision' => $first['revision'], 'episode_id' => $episode['entity_id'],
            'occurred_at' => '2026-11-03T07:10:00Z',
        ]))->assertJsonPath('results.0.status', 'accepted');

        $a = collect($this->as($phoneA)->getJson('/v1/sync/pull')->json('changes'));
        $b = collect($this->as($phoneB)->getJson('/v1/sync/pull')->json('changes'));
        $this->assertEquals($a, $b);
        $this->assertCount(1, $a->where('type', 'episode'));
        $this->assertCount(1, $a->where('type', 'symptom'));
        $this->assertSame($episode['entity_id'], $a->firstWhere('type', 'symptom')['episode_id']);
        $this->assertSame('2026-11-03T07:10:00Z', $a->firstWhere('type', 'symptom')['occurred_at']);
    }

    public function test_free_window_starts_on_first_save_and_expiry_blocks_only_new_entries(): void
    {
        $a = $this->account();
        $this->as($a)->getJson('/v1/access')->assertJsonPath('free_start', null);
        $this->travelTo('2026-11-01T09:00:00Z');
        $a = $this->account();
        $ep = $this->mutation('episode', ['kind' => 'migraine', 'status' => 'active']);
        $rev = $this->push($a, $ep)->json('results.0.revision');
        $this->as($a)->getJson('/v1/access')->assertJsonPath('free_until', '2026-12-31T09:00:00Z');
        // Pending offline entry saved before expiry.
        $offline = $this->mutation('symptom', ['code' => 'fatigue'], ['saved_at' => '2026-12-31T08:59:00Z']);

        $this->travelTo('2026-12-31T09:00:00Z');
        $a = ['user' => $a['user']] + app(TokenService::class)->issue($a['user'], $a['device']);
        $this->push($a, $this->mutation('symptom', ['code' => 'nausea']))->assertJsonPath('results.0.status', 'access_denied');
        // Ending the open attack is a correction, so it still works.
        $this->push($a, $this->mutation('episode', ['kind' => 'migraine', 'status' => 'ended'], ['entity_id' => $ep['entity_id'], 'base_revision' => $rev]))
            ->assertJsonPath('results.0.status', 'accepted');
        $this->push($a, $offline)->assertJsonPath('results.0.status', 'accepted');
        // A forged future save time does not help.
        $this->push($a, $this->mutation('symptom', [], ['saved_at' => '2027-02-01T00:00:00Z']))->assertJsonPath('results.0.status', 'access_denied');
        $this->as($a)->getJson('/v1/sync/pull')->assertOk();
    }

    public function test_stale_device_generation_is_refused(): void
    {
        $a = $this->account();
        $this->as($a)->postJson('/v1/sync/push', ['device_generation' => 2, 'mutations' => [$this->mutation('symptom')]])->assertStatus(409);
    }

    public function test_delete_account_removes_everything_and_is_idempotent(): void
    {
        $a = $this->account();
        $this->push($a, $this->mutation('symptom', ['code' => 'nausea']));
        $this->as($a)->deleteJson('/v1/me')->assertStatus(400);
        $key = (string) Str::uuid();
        $receipt = $this->as($a)->withHeaders(['Idempotency-Key' => $key])->deleteJson('/v1/me')->assertStatus(202)->json('receipt_id');
        $this->assertSame(0, \DB::table('records')->count());
        $this->assertSame(0, \DB::table('users')->count());
        $this->as($a)->getJson('/v1/me')->assertStatus(401);
        $this->postJson('/v1/auth/refresh', ['refresh_token' => $a['refresh_token']])->assertStatus(401);
        $this->getJson('/v1/deletions/'.$receipt)->assertJsonPath('status', 'completed');
    }
}
