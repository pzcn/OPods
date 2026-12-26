package dev.pedroz.opods

import com.topjohnwu.superuser.Shell
import java.io.InputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RootShutterTest {
    @Test fun focusReadOnlyUsesALiveGrantAndAFixedReadOnlyCommand() = runBlocking {
        val shell = TestShell()
        var requests = 0
        val shutter = RootShutter { requests++; shell }
        assertNull(shutter.foregroundPackage())
        assertEquals(0, requests)
        assertEquals(AccessStatus.READY, shutter.authorize())
        shell.lines = listOf("mCurrentFocus=Window{deafbeef u0 com.android.camera/.CameraActivity}")
        assertEquals("com.android.camera", shutter.foregroundPackage())
        shell.lines = listOf("mCurrentFocus=null")
        assertNull(shutter.foregroundPackage())
        shell.alive = false
        assertNull(shutter.foregroundPackage())
        assertEquals(1, requests)
        assertEquals(listOf(FOCUS_QUERY, FOCUS_QUERY), shell.commands)
        shutter.close()
    }

    @Test fun focusQueryTimeoutNeverTriggersAKeyOrAnotherAuthorization() = runBlocking {
        val shell = TestShell()
        shell.result = object : CompletableFuture<Shell.Result>() {
            override fun get(timeout: Long, unit: TimeUnit): Shell.Result {
                assertEquals(FOCUS_TIMEOUT_MS, unit.toMillis(timeout))
                throw TimeoutException()
            }
        }
        var requests = 0
        val shutter = RootShutter { requests++; shell }
        assertEquals(AccessStatus.READY, shutter.authorize())
        assertNull(shutter.foregroundPackage())
        assertEquals(listOf(FOCUS_QUERY), shell.commands)
        assertEquals(1, requests)
        shutter.close()
    }

    @Test fun onlyExplicitAuthorizationOpensAShellAndADeadShellIsNeverReplaced() = runBlocking {
        val caller = Thread.currentThread()
        val shell = TestShell()
        var requests = 0
        val shutter = RootShutter {
            assertNotSame(caller, Thread.currentThread())
            requests++
            shell
        }
        assertEquals(AccessStatus.INACTIVE, shutter.current())
        assertEquals(ShutterResult.UNAVAILABLE, shutter.send())
        assertEquals(0, requests)
        assertEquals(AccessStatus.READY, shutter.authorize())
        assertTrue(shell.commands.isEmpty())
        assertEquals(ShutterResult.SENT, shutter.send())
        shell.alive = false
        assertEquals(AccessStatus.UNAVAILABLE, shutter.current())
        assertEquals(ShutterResult.UNAVAILABLE, shutter.send())
        shutter.close()
        assertTrue(shell.released.await(2, TimeUnit.SECONDS))
        assertEquals(AccessStatus.INACTIVE, shutter.authorize())
        assertEquals(1, requests)
        assertEquals(listOf("/system/bin/input keyevent 27"), shell.commands)
    }

    @Test fun nonRootShellIsDiscardedWithoutSending() = runBlocking {
        val shell = TestShell(root = false)
        val shutter = RootShutter { shell }
        assertEquals(AccessStatus.DENIED, shutter.authorize())
        assertTrue(shell.released.await(2, TimeUnit.SECONDS))
        assertEquals(ShutterResult.UNAVAILABLE, shutter.send())
        assertTrue(shell.commands.isEmpty())
    }

    @Test fun disconnectDiscardsALateGrant() = runBlocking {
        val shell = TestShell()
        val started = CompletableDeferred<Unit>()
        val grant = CountDownLatch(1)
        val shutter = RootShutter {
            started.complete(Unit)
            check(grant.await(3, TimeUnit.SECONDS))
            shell
        }
        val pending = async { shutter.authorize() }
        withTimeout(2_000) { started.await() }
        shutter.close()
        grant.countDown()
        assertEquals(AccessStatus.INACTIVE, pending.await())
        assertTrue(shell.released.await(2, TimeUnit.SECONDS))
        assertEquals(ShutterResult.UNAVAILABLE, shutter.send())
    }

    @Test fun cancellationDuringDispatchClosesTheShellWithoutRetry() = runBlocking {
        val shell = TestShell()
        shell.result = CompletableFuture()
        val shutter = RootShutter { shell }
        assertEquals(AccessStatus.READY, shutter.authorize())
        val pending = async { shutter.send() }
        withTimeout(2_000) { shell.enqueued.await() }
        pending.cancelAndJoin()
        assertTrue(shell.released.await(2, TimeUnit.SECONDS))
        assertEquals(ShutterResult.UNAVAILABLE, shutter.send())
        assertEquals(1, shell.commands.size)
    }

    @Test fun aTimedOutPressCannotBeRetriedOnTheSameShell() = runBlocking {
        val shell = TestShell()
        shell.result = object : CompletableFuture<Shell.Result>() {
            override fun get(timeout: Long, unit: TimeUnit): Shell.Result {
                assertEquals(3_000L, unit.toMillis(timeout))
                throw TimeoutException()
            }
        }
        val shutter = RootShutter { shell }
        assertEquals(AccessStatus.READY, shutter.authorize())
        assertEquals(ShutterResult.FAILED, shutter.send())
        assertTrue(shell.released.await(2, TimeUnit.SECONDS))
        assertEquals(ShutterResult.UNAVAILABLE, shutter.send())
        assertEquals(1, shell.commands.size)
    }

    private class TestShell(val root: Boolean = true) : Shell() {
        var alive = true
        val released = CountDownLatch(1)
        val enqueued = CompletableDeferred<Unit>()
        val commands = mutableListOf<String>()
        var lines = emptyList<String>()
        var result = CompletableFuture.completedFuture<Result>(object : Result() {
            override fun getCode() = 0
            override fun getOut() = lines
            override fun getErr() = emptyList<String>()
        })

        override fun close() = released.countDown()
        override fun getStatus() = if (root) ROOT_SHELL else NON_ROOT_SHELL
        override fun isAlive() = alive
        override fun execTask(task: Task) = error("Unexpected raw shell task")
        override fun submitTask(task: Task) = error("Unexpected raw shell task")
        override fun waitAndClose(timeout: Long, unit: TimeUnit) = error("Unexpected blocking close")
        override fun newJob() = object : Job() {
            override fun add(vararg cmds: String) = apply { commands.addAll(cmds) }
            override fun enqueue() = result.also { enqueued.complete(Unit) }
            override fun add(input: InputStream) = error("Unexpected input")
            override fun to(stdout: MutableList<String>?) = apply {
                check(commands.last() == FOCUS_QUERY && stdout != null)
            }
            override fun to(stdout: MutableList<String>?, stderr: MutableList<String>?) = error("Unexpected output")
            override fun exec() = error("Unexpected synchronous job")
            override fun submit(executor: Executor?, cb: ResultCallback?) = error("Unexpected submit")
        }
    }
}
