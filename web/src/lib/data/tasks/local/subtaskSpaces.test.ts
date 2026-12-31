import { describe, expect, it } from 'vitest';
import type { SpaceId, TaskId } from '$lib/data/ids';
import { LocalStore } from '$lib/data/local/LocalStore';
import { memoryDatabase } from '$lib/data/local/testing/memoryDatabase';
import { memoryDb, run } from '$lib/data/local/testing/memoryDb';
import { SqliteProjectRepository } from '$lib/data/projects/local/SqliteProjectRepository';
import { SqliteSpaceRepository, spaceStatements } from '$lib/data/spaces/local/SqliteSpaceRepository';
import { dayClock } from '$lib/data/time/Clock';
import { emptyTask, type NewTask } from '../Task';
import { SqliteTaskRepository } from './SqliteTaskRepository';

const HERE = 'here' as SpaceId;
const THERE = 'there' as SpaceId;

/** A project is only of its own space: no task keeps one of the space it left. */
describe('a task with subtasks goes to another space', () => {
	async function fixture() {
		const sql = await memoryDb();
		run(sql, [
			...spaceStatements({ id: HERE, name: 'University', palette: 1, prompt: '', people: [] }, 0),
			...spaceStatements({ id: THERE, name: 'Home', palette: 2, prompt: '', people: [] }, 1)
		]);
		const store = new LocalStore(memoryDatabase(sql), dayClock(20_000));
		const projects = new SqliteProjectRepository(store);
		const tasks = new SqliteTaskRepository(store, projects, new SqliteSpaceRepository(store));
		const project = async (space: SpaceId, name: string) => (await projects.ensure(space, name))!.id;
		const add = (title: string, more: Partial<NewTask> = {}) => tasks.add({ ...emptyTask(HERE), title, ...more });
		const task = async (id: TaskId) => (await store.tasks.current()).find((t) => t.id === id)!;
		return { sql, store, tasks, project, add, task };
	}

	it('a subtask with a project of its own leaves it too', async ({ onTestFinished }) => {
		const { sql, store, tasks, project, add, task } = await fixture();
		onTestFinished(() => sql.close());
		const thesis = await project(HERE, 'Thesis');
		const flat = await project(HERE, 'Flat');
		const garden = await project(THERE, 'Garden');
		const parent = await add('Move', { projectId: thesis });
		const same = await add('Boxes', { parentId: parent.id });
		const own = await add('Van', { parentId: parent.id, who: 'Anna Neri' });
		await tasks.update({ ...own, projectId: flat });
		expect(await task(own.id)).toMatchObject({ projectId: flat, parentId: parent.id });

		await tasks.update({ ...(await task(parent.id)), space: THERE, projectId: garden });
		expect(await task(parent.id)).toMatchObject({ space: THERE, projectId: garden });
		expect(await task(same.id)).toMatchObject({ space: THERE, projectId: garden });
		expect(await task(own.id)).toMatchObject({ space: THERE, projectId: null, who: 'Anna Neri' });
		// who it is for goes with it
		expect((await store.spaces.current()).find((s) => s.id === THERE)!.people.map((p) => p.name)).toEqual(['Anna Neri']);
	});

	it('the task itself has no project of the space it left, whoever says so', async ({ onTestFinished }) => {
		const { sql, tasks, project, add, task } = await fixture();
		onTestFinished(() => sql.close());
		const thesis = await project(HERE, 'Thesis');
		const parent = await add('Move', { projectId: thesis });
		const child = await add('Boxes', { parentId: parent.id });
		await tasks.update({ ...parent, space: THERE });
		expect(await task(parent.id)).toMatchObject({ space: THERE, projectId: null });
		expect(await task(child.id)).toMatchObject({ space: THERE, projectId: null });
	});

	it('a project changed in the same space leaves the subtasks with one of their own', async ({ onTestFinished }) => {
		const { sql, tasks, project, add, task } = await fixture();
		onTestFinished(() => sql.close());
		const thesis = await project(HERE, 'Thesis');
		const flat = await project(HERE, 'Flat');
		const exams = await project(HERE, 'Exams');
		const parent = await add('Move', { projectId: thesis });
		const same = await add('Boxes', { parentId: parent.id });
		const own = await add('Van', { parentId: parent.id });
		await tasks.update({ ...own, projectId: flat });
		await tasks.update({ ...(await task(parent.id)), projectId: exams });
		expect((await task(same.id)).projectId).toBe(exams);
		expect((await task(own.id)).projectId).toBe(flat);
	});

	it('made a subtask of a task of another space, it leaves its project', async ({ onTestFinished }) => {
		const { sql, tasks, project, add, task } = await fixture();
		onTestFinished(() => sql.close());
		const flat = await project(HERE, 'Flat');
		const van = await add('Van', { projectId: flat, who: 'Anna' });
		const parent = await add('Move', { space: THERE });
		expect(await tasks.setParent(van.id, parent.id)).toBe(true);
		expect(await task(van.id)).toMatchObject({ space: THERE, projectId: null, parentId: parent.id, who: 'Anna' });
		// and one written under it, in another space, is of its parent's
		const written = await add('Keys', { projectId: flat, parentId: parent.id });
		expect(await task(written.id)).toMatchObject({ space: THERE, projectId: null });
	});
});
